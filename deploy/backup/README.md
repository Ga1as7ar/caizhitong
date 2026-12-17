# 每日全量备份说明

材智通采用 **双重备份** 策略：

| 层级 | 执行者 | 时间 | 内容 | 位置 |
|---|---|---|---|---|
| ① 内置备份 | 后端定时任务（模块 C，`czt.backup.cron`） | 每天 02:30（`BACKUP_CRON`） | 数据库全量：容器内有 `pg_dump` 时使用 `pg_dump`，否则 JDBC 导出所有业务表为 SQL/CSV zip | 容器 `/app/backups` → 宿主机 `deploy/data/backups/` |
| ② 宿主机备份 | 宿主机 cron + [`backup.sh`](backup.sh) | 建议每天 03:10 | 数据库（`pg_dump -Fc`）+ 角色 + 本地文件 + MinIO 桶 + `.env`，附 SHA256 校验 | `deploy/data/host-backups/czt-YYYYmmdd-HHMMSS/`（可用 `BACKUP_ROOT` 指向 NAS） |

- 内置备份的保留天数由 `BACKUP_RETAIN_DAYS`（默认 30）控制；管理员也可在「系统管理 → 备份」页面点击“立即备份”（`POST /api/v1/backups/run`）并下载备份文件。
- 后端镜像已安装 `postgresql15-client`（`pg_dump` 15.x，与数据库同主版本），并在 compose 中注入 `PGHOST/PGUSER/PGPASSWORD/PGDATABASE`，内置备份可直接调用 `pg_dump`。
- **3-2-1 建议**：至少 3 份副本、2 种介质、1 份异地。可将 `BACKUP_ROOT` 设为挂载的 NAS 目录，或在 `backup.sh` 之后追加 `rclone`/`rsync` 同步到学校云盘。

## 配置宿主机定时任务

```bash
chmod +x /opt/caizhitong/deploy/backup/*.sh
crontab -e
# 每天 03:10 执行, 日志追加
10 3 * * * /opt/caizhitong/deploy/backup/backup.sh >> /var/log/czt-backup.log 2>&1
```

可调环境变量：`BACKUP_ROOT`（备份根目录）、`RETAIN_DAYS`（保留天数，默认 30）、`COMPOSE_FILE`。

## 恢复

```bash
# 从宿主机备份目录恢复(含文件与 MinIO)
deploy/backup/restore.sh deploy/data/host-backups/czt-20261110-031000

# 从后端内置备份文件恢复(支持 .dump / .sql / .sql.gz / .zip)
deploy/backup/restore.sh deploy/data/backups/<文件名>

# 非交互(脚本化演练)
FORCE=1 deploy/backup/restore.sh <备份>
```

恢复流程：校验 SHA256 → 停止 backend/frontend → 断开连接并重建数据库 → 导入 → 恢复文件与 MinIO → 启动服务。
**建议每学期做一次恢复演练**：在另一台机器上 `docker compose up -d postgres minio` 后执行恢复，登录核对材料数量与最近流水。
