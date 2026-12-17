# 材智通 · 智慧材料库数字化管理系统

> 实验室材料库 **一键可查、全程可追溯、报表自动生成**。
> 覆盖材料建档 → 入库贴码 → 扫码领用/审批 → 归还/报废 → 盘点 → 预警补货 → 学期/经费报表的全流程，支持手机扫码（PWA，可离线）。

## 目录

- [功能清单](#功能清单)
- [技术栈](#技术栈)
- [目录结构](#目录结构)
- [快速开始](#快速开始)
- [默认账号](#默认账号)
- [文档索引](#文档索引)
- [验收指标对照](#验收指标对照)

## 功能清单

按需求优先级（MoSCoW）列出，“状态”在合并 main 并联调后由各模块负责人更新（✅ 已完成 / 🚧 开发中 / ⏳ 计划中）。

### 必须做（Must）

| 功能 | 说明 | 负责模块 | 状态 |
|---|---|---|---|
| 账号与角色权限 | 6 种角色（游客/学生/实验员/教师PI/采购员/管理员），JWT + 角色层级 | 周星凯 | 🚧 |
| 类目树与材料建档 | 大类→子类，品牌/型号/规格/单价/安全库存，Excel 批量导入 | 周星凯 | 🚧 |
| 批次入库 + 二维码标签 | 每次入库生成批次与二维码，A4/热敏标签打印 | 李乐 / 游子麟 | 🚧 |
| 扫码领用 | 手机摄像头扫码 → 选项目/用途 → 提交，FEFO 自动分配批次，防超卖 | 李乐 / 刘玮柏 | 🚧 |
| 归还 / 报废 | 部分归还回加原批次，报废拍照留证 | 李乐 / 刘玮柏 | 🚧 |
| 流水追溯 | “谁/何时/领多少/用于什么” 5 秒可查 | 李乐 / 刘玮柏 | 🚧 |
| 学期耗材汇总 / 经费对应表 | Excel/PDF 导出，财务模板与代码分离 | 游子麟 / 刘宇 | 🚧 |
| 低库存 / 临期预警 | 实时 + 每日扫描，站内信/邮件 | 游子麟 / 刘宇 | 🚧 |
| HTTPS + 审计日志 | 全站 TLS，关键操作审计 | 席爱杨 / 周星凯 | ✅（部署侧） |
| 每日自动全量备份 | 后端定时 pg_dump + 宿主机脚本双重备份 | 游子麟 / 席爱杨 | ✅（部署侧） |

### 应该做（Should）

| 功能 | 说明 | 负责模块 | 状态 |
|---|---|---|---|
| 大额领用审批 | 超阈值进入教师/PI 审批 | 李乐 / 刘玮柏 | 🚧 |
| 月度个人限额 | 学生按月金额限额 | 李乐 | 🚧 |
| 盘点 | 扫码盘点、差异自动生成调整单 | 李乐 / 刘玮柏 | 🚧 |
| 采购计划 | 由预警一键生成建议采购量，合同附件 | 游子麟 / 刘宇 | 🚧 |
| 仪表盘 | 库存金额、趋势、Top N、类目占比 | 游子麟 / 刘宇 | 🚧 |
| 新手模式 | 首次使用逐步引导 | 刘玮柏 / 刘宇 | 🚧 |

### 可以做（Could）

| 功能 | 说明 | 负责模块 | 状态 |
|---|---|---|---|
| PWA 离线 | 断网可查基础数据，领用离线排队、联网后幂等重放 | 刘玮柏 | 🚧 |
| LDAP 统一身份认证 | 对接学校统一身份 | 周星凯 | 🚧 |
| 企业微信机器人通知 | 预警推送到群 | 游子麟 | 🚧 |
| Kubernetes 部署 | 由 Compose 平滑迁移 | 刘宇 | ⏳（已给出迁移方案） |
| 开放 API / 移动端 v2.0 | 见《架构设计》扩展规划 | — | ⏳ |

## 技术栈

| 层 | 技术 |
|---|---|
| 后端 | Java 21、Spring Boot 3.5、Spring Security + JWT、MyBatis-Plus、Flyway、Caffeine、springdoc-openapi、EasyExcel、PDFBox、ZXing |
| 前端 | React 18、Vite 7、TypeScript、Ant Design 5 / Pro Components、ECharts、@zxing/browser 扫码、vite-plugin-pwa（Workbox） |
| 数据 | PostgreSQL 15、MinIO（对象存储，可回退本地目录） |
| 部署 | Docker Compose（Nginx HTTPS 终结 + 反向代理），可迁移 Kubernetes |
| CI/CD | GitLab CI（`.gitlab-ci.yml`，Testcontainers + docker:dind），GitHub Actions 等价版本 |
| 测试 | JUnit 5 + Testcontainers、Vitest、k6 压测 |

## 目录结构

```
.
├── backend/                 后端 Spring Boot 工程
│   ├── Dockerfile           多阶段镜像(分层 jar, 非 root, 内置 pg_dump 15)
│   └── src/main/resources/db/migration/   Flyway 迁移(V1 骨架, V10+ 各模块)
├── frontend/                前端 React + Vite + PWA
│   ├── Dockerfile           node 构建 → nginx 运行
│   └── nginx/               Nginx 配置(HTTPS、反代、缓存、安全头)
├── deploy/
│   ├── docker-compose.yml       生产/演示一键部署
│   ├── docker-compose.dev.yml   开发依赖(PostgreSQL/MinIO/Mailpit)
│   ├── .env.example             全部环境变量(带注释)
│   ├── certs/gen-self-signed.sh 自签证书(含局域网 IP, 手机扫码演示)
│   ├── backup/                  backup.sh / restore.sh / 说明
│   └── seed/                    演示数据 seed.py、对账 verify_report.py
├── loadtest/                k6 压测脚本与 run.sh
├── docs/                    API 契约、部署说明、操作手册、数据库字典、架构设计、分工进度
├── .gitlab-ci.yml           GitLab CI
├── .github/workflows/ci.yml GitHub Actions(可选)
└── Makefile                 常用命令入口 (make help)
```

## 快速开始

### 环境要求

- 开发：JDK 21、Maven 3.9、Node.js 22 + pnpm（`corepack enable`）、Docker（含 Compose v2）
- 部署：仅需 Docker 24+ 与 Docker Compose v2，2 核 4 GB 内存起

### 开发模式

```bash
make dev-up                         # 启动 PostgreSQL(5433) / MinIO(9100,9101) / Mailpit(8025,1025)
cd backend && mvn spring-boot:run   # 后端 http://localhost:8080 (Flyway 自动建表)
#   提示: 使用开发 MinIO 需导出 MINIO_ENDPOINT=http://localhost:9100, 或直接 make backend-run
cd frontend && pnpm install && pnpm dev   # 前端 http://localhost:5173 (/api 代理到 8080)
```

接口文档：<http://localhost:8080/swagger-ui.html>；邮件查看：<http://localhost:8025>。

### 生产 / 演示部署（Docker Compose）

```bash
cd deploy
./certs/gen-self-signed.sh          # 生成含本机局域网 IP 的 HTTPS 证书
cp .env.example .env && vi .env     # 修改【必改】项: 数据库/MinIO 密码、JWT 密钥
docker compose up -d --build        # 或在仓库根目录执行 make up
```

访问 `https://<本机IP>:8443`（HTTP 8088 自动跳转）。手机扫码演示、升级回滚、备份恢复见 [部署说明](docs/部署说明.md)。

### 演示数据与验收

```bash
make seed            # 通过 REST API 生成用户/类目/60 种材料/项目/入库/约 600 条历史领用
make verify-report   # 经费对应表导出 与 人工核对期望值 比对(误差 <5%)
make loadtest        # k6: 100 并发 × 15 分钟 (冒烟: make loadtest-smoke)
```

## 默认账号

| 账号 | 密码 | 角色 | 说明 |
|---|---|---|---|
| `admin` | `Admin@123` | 管理员 | Flyway 初始化创建，**首次登录请立即修改** |
| `labadmin1`/`labadmin2` | `Czt@2026` | 实验员 | 执行 `make seed` 后存在 |
| `teacher1`/`teacher2` | `Czt@2026` | 教师/PI | 同上 |
| `purchaser1` | `Czt@2026` | 采购员 | 同上 |
| `stu001`~`stu030` | `Czt@2026` | 学生 | 同上 |
| — | — | 游客 | 登录页“游客访问”，只读 |

## 文档索引

| 文档 | 内容 |
|---|---|
| [docs/API.md](docs/API.md) | REST 接口契约（冻结版），运行时 OpenAPI：`/swagger-ui.html` |
| [docs/部署说明.md](docs/部署说明.md) | 一键部署、HTTPS 证书、手机扫码演示、升级回滚、备份恢复、LDAP/邮件/企业微信、K8s 迁移 |
| [docs/操作手册.md](docs/操作手册.md) | 按角色的操作步骤、扫码领用、离线使用、常见问题 |
| [docs/数据库字典.md](docs/数据库字典.md) | 全部表/字段/约束/索引（`make docs` 由迁移脚本自动生成） |
| [docs/架构设计.md](docs/架构设计.md) | 架构图、模块划分、时序图、一致性/安全/性能设计、扩展规划 |
| [docs/项目分工与进度.md](docs/项目分工与进度.md) | 六人分工矩阵、8 周甘特图、风险与应对 |
| [deploy/backup/README.md](deploy/backup/README.md) | 每日全量备份与恢复 |
| [loadtest/README.md](loadtest/README.md) | 压测方法与结果解读 |

## 验收指标对照

| 验收项 | 指标 | 验证方式 | 工具/文件 |
|---|---|---|---|
| 性能 | 100 并发持续 15 分钟零错误，接口响应 < 500ms | k6 场景：扫码解析 → 预检 → 领用（幂等键）→ 查询流水；阈值 `http_req_failed==0`、`p(95)<500` | `make loadtest`，[loadtest/](loadtest/README.md) |
| 报表准确性 | 导入模拟历史记录，导出汇总与人工核对误差 < 5% | seed 通过 API 写入约 600 条领用 + 归还，并按成功请求独立计算期望值；`verify_report.py` 与 `/reports/preview/fund-mapping` 逐项目比对 | `make seed && make verify-report` |
| 部署 | Docker Compose 单机快速部署，可迁移 K8s | `make up` 一键启动；健康检查与依赖顺序 | [deploy/](deploy/docker-compose.yml)，[部署说明](docs/部署说明.md) |
| CI | push 即跑单元测试与镜像构建 | GitLab Runner：test → build → image → deploy(手动) | [.gitlab-ci.yml](.gitlab-ci.yml) |
| 安全 | HTTPS + 审计日志 | Nginx TLS1.2/1.3 + HSTS/CSP；后端 `@AuditLog` 切面写 `audit_log` | [nginx](frontend/nginx/default.conf)，[架构设计](docs/架构设计.md) |
| 备份 | 每日自动全量备份 | 后端 02:30 内置备份 + 宿主机 cron `backup.sh`；`restore.sh` 演练 | [deploy/backup/](deploy/backup/README.md) |
| 文档 | 操作手册、部署说明、接口文档、数据库字典齐全 | 见上方文档索引 | `docs/` |
