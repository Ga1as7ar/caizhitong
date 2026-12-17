# =====================================================================
# 材智通 常用命令 (在仓库根目录执行 `make help` 查看)
# =====================================================================
SHELL := /bin/bash
.DEFAULT_GOAL := help

COMPOSE      := docker compose -f deploy/docker-compose.yml --env-file deploy/.env
COMPOSE_DEV  := docker compose -f deploy/docker-compose.dev.yml
BASE_URL     ?= https://localhost:8443
ADMIN        ?= admin
PASSWORD     ?= Admin@123
DURATION     ?= 15m
VUS          ?= 100
PNPM         ?= pnpm

.PHONY: help dev-up dev-down dev-logs backend-run backend-test frontend-install frontend-build frontend-check \
        build up down restart ps logs certs env seed verify-report loadtest loadtest-smoke backup restore docs lint-scripts

help: ## 显示帮助
	@awk 'BEGIN {FS = ":.*##"; printf "用法: make <目标>\n\n"} /^[a-zA-Z_-]+:.*##/ { printf "  \033[36m%-18s\033[0m %s\n", $$1, $$2 }' $(MAKEFILE_LIST)

# ---------------------------------------------------------------- 开发
dev-up: ## 启动开发依赖(PostgreSQL:5433 / MinIO:9100,9101 / Mailpit:8025,1025)
	$(COMPOSE_DEV) up -d --wait postgres minio mailpit
	$(COMPOSE_DEV) run --rm minio-init >/dev/null
	@echo "依赖已就绪: postgres=localhost:5433  minio=http://localhost:9101  mailpit=http://localhost:8025"

dev-down: ## 停止开发依赖(保留数据卷; 清空数据用 `docker compose -f deploy/docker-compose.dev.yml down -v`)
	$(COMPOSE_DEV) down

dev-logs: ## 查看开发依赖日志
	$(COMPOSE_DEV) logs -f --tail=100

backend-run: ## 本地运行后端(连接 dev-up 的依赖)
	cd backend && MINIO_ENDPOINT=http://localhost:9100 mvn spring-boot:run

backend-test: ## 后端单元/集成测试(需要 Docker, Testcontainers 自动拉起 PostgreSQL)
	cd backend && mvn -B verify

frontend-install: ## 安装前端依赖
	cd frontend && $(PNPM) install --frozen-lockfile

frontend-check: frontend-install ## 前端类型检查 + Lint + 单测
	cd frontend && $(PNPM) typecheck && $(PNPM) lint && $(PNPM) test

frontend-build: frontend-install ## 构建前端到 frontend/dist
	cd frontend && $(PNPM) build

# ---------------------------------------------------------------- 部署
env: ## 若不存在则从模板生成 deploy/.env
	@test -f deploy/.env || (cp deploy/.env.example deploy/.env && echo "已生成 deploy/.env, 请修改其中【必改】项")

certs: ## 生成自签 HTTPS 证书(含局域网 IP)
	bash deploy/certs/gen-self-signed.sh

build: env ## 构建前后端镜像
	$(COMPOSE) build

up: env ## 一键启动全部服务(HTTPS https://localhost:8443)
	@test -s deploy/certs/server.crt || bash deploy/certs/gen-self-signed.sh
	mkdir -p deploy/data/{backups,logs,files,nginx-logs,loadtest} deploy/templates deploy/fonts
	@# 后端容器以 uid 10001 运行: Linux 下需让其可写 bind mount 目录 (借助一次性容器, 无需 sudo)
	docker run --rm -v "$$PWD/deploy/data:/d" alpine:latest chown -R 10001:10001 /d/backups /d/logs /d/files
	$(COMPOSE) up -d --build
	$(COMPOSE) up -d --wait backend frontend
	@echo "访问: $(BASE_URL)   默认账号 admin / Admin@123 (首次登录请修改)"

down: ## 停止全部服务(保留数据)
	$(COMPOSE) down

restart: ## 重启后端与前端
	$(COMPOSE) restart backend frontend

ps: ## 服务状态
	$(COMPOSE) ps

logs: ## 跟踪日志(make logs S=backend 只看后端)
	$(COMPOSE) logs -f --tail=200 $(S)

backup: ## 立即执行宿主机全量备份
	bash deploy/backup/backup.sh

restore: ## 恢复(make restore FROM=deploy/data/host-backups/czt-xxxx)
	bash deploy/backup/restore.sh $(FROM)

# ---------------------------------------------------------------- 数据与验收
seed: ## 通过 REST API 生成演示数据(约 600 条历史领用)
	python3 deploy/seed/seed.py --base-url $(BASE_URL) --insecure --admin $(ADMIN) --password $(PASSWORD)

verify-report: ## 比对经费对应表导出与 seed 期望值(误差 <5%)
	python3 deploy/seed/verify_report.py --base-url $(BASE_URL) --insecure --admin $(ADMIN) --password $(PASSWORD)

loadtest: ## k6 压测: 100 VU × 15 分钟 (DURATION=1m VUS=10 可冒烟)
	BASE_URL=$(BASE_URL) DURATION=$(DURATION) VUS=$(VUS) ADMIN=$(ADMIN) PASSWORD=$(PASSWORD) bash loadtest/run.sh

loadtest-smoke: ## k6 冒烟压测: 10 VU × 1 分钟
	$(MAKE) loadtest DURATION=1m VUS=10

# ---------------------------------------------------------------- 文档与检查
docs: ## 根据 Flyway 迁移脚本重新生成 docs/数据库字典.md
	python3 docs/tools/gen_db_dict.py

lint-scripts: ## 检查 Shell/Python 脚本语法与 compose 配置
	bash -n deploy/certs/gen-self-signed.sh deploy/backup/backup.sh deploy/backup/restore.sh loadtest/run.sh frontend/nginx/docker-entrypoint.d/10-ensure-cert.sh
	python3 -m py_compile deploy/seed/seed.py deploy/seed/verify_report.py docs/tools/gen_db_dict.py
	POSTGRES_PASSWORD=x MINIO_SECRET_KEY=x docker compose -f deploy/docker-compose.yml --env-file deploy/.env.example config -q
	docker compose -f deploy/docker-compose.dev.yml config -q
	@echo "OK"
