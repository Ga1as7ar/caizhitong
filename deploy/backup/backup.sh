#!/usr/bin/env bash
# =====================================================================
# 材智通 宿主机全量备份脚本 (与后端内置每日备份互为冗余)
#   备份内容: PostgreSQL 全库(pg_dump 自定义格式) + 上传文件(本地存储目录) + MinIO 存储桶数据 + .env
#   用法:    deploy/backup/backup.sh            # 备份到 deploy/data/host-backups/
#            BACKUP_ROOT=/mnt/nas/czt deploy/backup/backup.sh
#   定时:    crontab -e 添加(每天 03:10, 避开后端 02:30 内置备份):
#            10 3 * * * /opt/caizhitong/deploy/backup/backup.sh >> /var/log/czt-backup.log 2>&1
#   保留:    RETAIN_DAYS 天(默认 30), 过期自动清理
#   依赖:    docker compose (在 postgres 容器内执行 pg_dump, 宿主机无需安装 PostgreSQL 客户端)
# =====================================================================
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
DEPLOY_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
COMPOSE_FILE="${COMPOSE_FILE:-$DEPLOY_DIR/docker-compose.yml}"
BACKUP_ROOT="${BACKUP_ROOT:-$DEPLOY_DIR/data/host-backups}"
RETAIN_DAYS="${RETAIN_DAYS:-30}"
TS="$(date +%Y%m%d-%H%M%S)"
TARGET="$BACKUP_ROOT/czt-$TS"

# 读取 .env 中的数据库名/用户 (不 source 整个文件, 避免值中特殊字符被 shell 解释)
env_get() {
  local key="$1" def="$2" val=""
  if [[ -f "$DEPLOY_DIR/.env" ]]; then
    val="$(grep -E "^${key}=" "$DEPLOY_DIR/.env" | tail -1 | cut -d= -f2- || true)"
  fi
  echo "${val:-$def}"
}
DB_NAME="$(env_get POSTGRES_DB caizhitong)"
DB_USER="$(env_get POSTGRES_USER caizhitong)"
BUCKET="$(env_get MINIO_BUCKET caizhitong)"

dc() { docker compose -f "$COMPOSE_FILE" "$@"; }
log() { echo "[$(date '+%F %T')] $*"; }

mkdir -p "$TARGET"
log "开始备份 → $TARGET"

# 1) 数据库: 自定义格式(-Fc) 支持并行/选择性恢复; 同时导出 globals(角色)
log "pg_dump $DB_NAME ..."
dc exec -T postgres pg_dump -U "$DB_USER" -d "$DB_NAME" -Fc -Z 6 --no-owner > "$TARGET/db.dump"
dc exec -T postgres pg_dumpall -U "$DB_USER" --globals-only > "$TARGET/globals.sql" 2>/dev/null || true
# 校验: 能列出目录即说明文件完整
dc exec -T postgres pg_restore --list < "$TARGET/db.dump" > /dev/null
log "数据库备份完成 ($(du -h "$TARGET/db.dump" | cut -f1))"

# 2) 本地存储文件 (MinIO 不可用时的回退目录)
if [[ -d "$DEPLOY_DIR/data/files" ]]; then
  # 目录属主为容器用户 uid 10001, 借助一次性容器打包以避免宿主机权限问题
  docker run --rm -v "$DEPLOY_DIR/data:/d:ro" -v "$TARGET:/out" alpine:latest \
    tar -C /d -czf /out/files.tar.gz files \
    || tar -C "$DEPLOY_DIR/data" -czf "$TARGET/files.tar.gz" files
  log "本地文件目录已打包"
fi

# 3) MinIO 存储桶: 使用一次性 mc 容器镜像到备份目录
if dc ps --status running --services 2>/dev/null | grep -qx minio; then
  NET="$(docker inspect -f '{{range $k,$v := .NetworkSettings.Networks}}{{$k}}{{end}}' "$(dc ps -q minio)")"
  MINIO_USER="$(env_get MINIO_ACCESS_KEY minioadmin)"
  MINIO_PASS="$(env_get MINIO_SECRET_KEY minioadmin)"
  MC_IMAGE="$(env_get MINIO_MC_IMAGE pgsty/mc:latest)"
  mkdir -p "$TARGET/minio"
  docker run --rm --network "$NET" -v "$TARGET/minio:/backup" \
    -e MC_HOST_czt="http://${MINIO_USER}:${MINIO_PASS}@minio:9000" \
    "$MC_IMAGE" mirror --quiet --overwrite "czt/$BUCKET" "/backup/$BUCKET" \
    && log "MinIO 桶 $BUCKET 已镜像" || log "警告: MinIO 镜像失败(跳过)"
fi

# 4) 配置 (含密钥, 注意备份介质的访问权限)
[[ -f "$DEPLOY_DIR/.env" ]] && cp "$DEPLOY_DIR/.env" "$TARGET/env.backup" && chmod 600 "$TARGET/env.backup"

# 5) 汇总校验和
( cd "$TARGET" && find . -type f ! -name SHA256SUMS -print0 | xargs -0 shasum -a 256 > SHA256SUMS 2>/dev/null \
  || find . -type f ! -name SHA256SUMS -print0 | xargs -0 sha256sum > SHA256SUMS )

# 6) 清理过期备份
find "$BACKUP_ROOT" -maxdepth 1 -type d -name 'czt-*' -mtime +"$RETAIN_DAYS" -print -exec rm -rf {} + || true

log "备份完成: $TARGET ($(du -sh "$TARGET" | cut -f1))"
