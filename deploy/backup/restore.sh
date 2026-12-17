#!/usr/bin/env bash
# =====================================================================
# 材智通 恢复脚本
#   用法:
#     deploy/backup/restore.sh <备份目录 | db.dump | 后端内置备份 .sql/.sql.gz/.dump/.zip>
#   示例:
#     deploy/backup/restore.sh deploy/data/host-backups/czt-20261110-031000
#     deploy/backup/restore.sh deploy/data/backups/czt-20261110-023000.dump
#   流程: 停后端 → 重建数据库 → 导入 → (可选)恢复文件/MinIO → 启后端
#   ⚠ 会覆盖当前数据库! 默认要求交互确认, 设置 FORCE=1 跳过确认。
# =====================================================================
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
DEPLOY_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
COMPOSE_FILE="${COMPOSE_FILE:-$DEPLOY_DIR/docker-compose.yml}"
SRC="${1:-}"

[[ -n "$SRC" && -e "$SRC" ]] || { echo "用法: $0 <备份目录或备份文件>" >&2; exit 1; }
# 转为绝对路径 (docker -v 挂载要求绝对路径)
SRC="$(cd "$(dirname "$SRC")" && pwd)/$(basename "$SRC")"

env_get() {
  local key="$1" def="$2" val=""
  [[ -f "$DEPLOY_DIR/.env" ]] && val="$(grep -E "^${key}=" "$DEPLOY_DIR/.env" | tail -1 | cut -d= -f2- || true)"
  echo "${val:-$def}"
}
DB_NAME="$(env_get POSTGRES_DB caizhitong)"
DB_USER="$(env_get POSTGRES_USER caizhitong)"
BUCKET="$(env_get MINIO_BUCKET caizhitong)"
dc() { docker compose -f "$COMPOSE_FILE" "$@"; }
log() { echo "[$(date '+%F %T')] $*"; }

# ---------- 定位数据库备份文件 ----------
DIR_MODE=0
if [[ -d "$SRC" ]]; then
  DIR_MODE=1
  DB_FILE="$SRC/db.dump"
  [[ -f "$DB_FILE" ]] || { echo "目录中未找到 db.dump" >&2; exit 1; }
  if [[ -f "$SRC/SHA256SUMS" ]]; then
    log "校验 SHA256 ..."
    ( cd "$SRC" && (shasum -a 256 -c SHA256SUMS --quiet 2>/dev/null || sha256sum -c SHA256SUMS --quiet) )
  fi
else
  DB_FILE="$SRC"
fi

if [[ "${FORCE:-0}" != "1" ]]; then
  read -r -p "⚠ 将用 $DB_FILE 覆盖数据库 $DB_NAME, 输入 YES 继续: " ans
  [[ "$ans" == "YES" ]] || { echo "已取消"; exit 1; }
fi

log "停止后端, 防止恢复期间写入"
dc stop backend frontend >/dev/null 2>&1 || true

log "重建数据库 $DB_NAME"
dc exec -T postgres psql -U "$DB_USER" -d postgres -v ON_ERROR_STOP=1 <<SQL
SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE datname = '$DB_NAME' AND pid <> pg_backend_pid();
DROP DATABASE IF EXISTS "$DB_NAME";
CREATE DATABASE "$DB_NAME" OWNER "$DB_USER" ENCODING 'UTF8';
SQL

TMPDIR_R="$(mktemp -d)"
trap 'rm -rf "$TMPDIR_R"' EXIT

case "$DB_FILE" in
  *.zip)
    # 后端内置备份在无 pg_dump 时导出为 zip, 其中含 .sql
    unzip -q "$DB_FILE" -d "$TMPDIR_R"
    SQL_IN="$(find "$TMPDIR_R" -name '*.sql' | head -1)"
    [[ -n "$SQL_IN" ]] || { echo "zip 中未找到 .sql" >&2; exit 1; }
    dc exec -T postgres psql -U "$DB_USER" -d "$DB_NAME" -v ON_ERROR_STOP=1 -q < "$SQL_IN"
    ;;
  *.sql.gz)
    gunzip -c "$DB_FILE" | dc exec -T postgres psql -U "$DB_USER" -d "$DB_NAME" -v ON_ERROR_STOP=1 -q
    ;;
  *.sql)
    dc exec -T postgres psql -U "$DB_USER" -d "$DB_NAME" -v ON_ERROR_STOP=1 -q < "$DB_FILE"
    ;;
  *)
    # pg_dump -Fc 自定义格式
    dc exec -T postgres pg_restore -U "$DB_USER" -d "$DB_NAME" --no-owner --exit-on-error < "$DB_FILE"
    ;;
esac
log "数据库恢复完成"

if [[ "$DIR_MODE" == "1" ]]; then
  if [[ -f "$SRC/files.tar.gz" ]]; then
    log "恢复本地文件目录"
    mkdir -p "$DEPLOY_DIR/data"
    # 目录属于容器用户 uid 10001 时, 借助一次性容器解压并修正属主 (无需 sudo)
    docker run --rm -v "$DEPLOY_DIR/data:/d" -v "$SRC:/b:ro" alpine:latest \
      sh -c 'tar -C /d -xzf /b/files.tar.gz && chown -R 10001:10001 /d/files' \
      || tar -C "$DEPLOY_DIR/data" -xzf "$SRC/files.tar.gz"
  fi
  if [[ -d "$SRC/minio/$BUCKET" ]] && dc ps --status running --services | grep -qx minio; then
    log "恢复 MinIO 桶 $BUCKET"
    NET="$(docker inspect -f '{{range $k,$v := .NetworkSettings.Networks}}{{$k}}{{end}}' "$(dc ps -q minio)")"
    docker run --rm --network "$NET" -v "$SRC/minio:/backup:ro" \
      -e MC_HOST_czt="http://$(env_get MINIO_ACCESS_KEY minioadmin):$(env_get MINIO_SECRET_KEY minioadmin)@minio:9000" \
      "$(env_get MINIO_MC_IMAGE pgsty/mc:latest)" mirror --quiet --overwrite "/backup/$BUCKET" "czt/$BUCKET" \
      || log "警告: MinIO 恢复失败, 请手工检查 (数据库已恢复)"
  fi
fi

log "启动后端与前端"
dc up -d --no-build backend frontend || dc up -d backend frontend
log "恢复完成。请登录系统抽查数据, 并在 审计日志 中确认。"
