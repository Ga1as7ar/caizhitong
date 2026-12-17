# 压测说明（k6）

验收指标：**100 并发持续 15 分钟零错误、接口响应 < 500ms**。

## 场景设计

脚本 [`scan-outbound.js`](scan-outbound.js) 模拟学生用手机扫码领用的完整链路，每个虚拟用户（VU）循环执行：

| 步骤 | 接口 | 标签 `name` | 说明 |
|---|---|---|---|
| 1 | `GET /api/v1/scan/resolve?code=CZT:B:<批次号>` | `scan_resolve` | 解析批次二维码 |
| 2 | `POST /api/v1/stock/outbound/check` | `outbound_check` | 预检库存/限额/审批 |
| 3 | `POST /api/v1/stock/outbound`（`Idempotency-Key`） | `outbound_submit` | 提交领用，扣减库存（条件更新防超卖） |
| 4 | `GET /api/v1/stock/transactions?mine=true`（约 20% 迭代） | `my_transactions` | 查看我的领用记录 |
| — | 思考时间 0.15~0.45 s（`THINK_MS=300`） | — | 模拟真人操作间隔 |

负载曲线：30 s 爬坡到 100 VU → 稳态 100 VU 持续 `DURATION`（默认 15 m）→ 10 s 收尾。

**setup 阶段**（不计入阈值）自动准备数据，保证压测过程不会因业务规则报错：

1. 管理员登录，记录并临时调高 `stock.monthly.quota.default`、`stock.approval.threshold.amount`（避免 4002 超限额、避免进入审批）；
2. 创建/复用压测账号 `lt_labadmin` 与 `lt_stu001`~`lt_stu050`（密码 `Czt@2026`），预先登录取得 token；
3. 创建 “压测专用” 类目、5 种 `压测耗材-N`（单价 0.01）、项目 `LT-PRESSURE-001`；
4. 以实验员身份为每种压测材料入库 **1,000,000** 件（已有足够库存则跳过），彻底避免 4001 库存不足；
5. 查询各材料 ACTIVE 批次，取其二维码内容作为扫码目标。

**teardown** 恢复系统参数原值。压测数据（`lt_*` 账号、压测类目/项目/流水）保留，便于复查；如需清理，可在管理端禁用账号，或在演示环境重建数据库。

## 运行

服务需先启动（`make up`），并确保管理员密码正确。

```bash
# 正式验收: 100 VU × 15 分钟
make loadtest
# 冒烟: 10 VU × 1 分钟
make loadtest-smoke
# 自定义
BASE_URL=https://192.168.1.20:8443 VUS=100 DURATION=15m PASSWORD='新密码' loadtest/run.sh
```

`run.sh` 优先使用本机 `k6`；未安装时自动使用 Docker 镜像 `grafana/k6`：

```bash
# 等价的手工命令 (Linux; macOS 上 run.sh 会自动把 localhost 改写为 host.docker.internal)
docker run --rm -i --network host \
  -e BASE_URL=https://localhost:8443 -e DURATION=1m -e VUS=10 \
  -v "$PWD/loadtest:/scripts:ro" grafana/k6 run --insecure-skip-tls-verify /scripts/scan-outbound.js

# 或通过 compose 中的 k6 服务 (profile: loadtest)
docker compose -f deploy/docker-compose.yml --env-file deploy/.env --profile loadtest run --rm k6
```

| 环境变量 | 默认值 | 说明 |
|---|---|---|
| `BASE_URL` | `https://localhost:8443` | 走 Nginx(HTTPS) 压测，更贴近真实；直连后端可用 `http://localhost:8080` |
| `VUS` | `100` | 并发用户数 |
| `DURATION` | `15m` | 稳态时长 |
| `RAMP` | `30s` | 爬坡时长 |
| `STUDENTS` | `50` | 压测学生账号数（多个 VU 共享账号） |
| `THINK_MS` | `300` | 每次迭代后的平均思考时间（毫秒），`0` 为全速 |
| `P95_MS` | `500` | p95 阈值 |
| `ADMIN` / `PASSWORD` | `admin` / `Admin@123` | 管理员账号 |

结果保存在 `loadtest/results/<时间戳>/`：`k6.log`（完整输出）、`summary.json`（全部指标）、`conclusion.txt`（结论）。

## 结果解读

脚本内置阈值（任一不满足 k6 退出码为 99，`run.sh` 输出“❌ 阈值未满足”）：

| 阈值 | 含义 |
|---|---|
| `http_req_failed{scenario:scan_outbound}: rate==0` | 压测期间 HTTP 4xx/5xx 必须为 0（**零错误**） |
| `http_req_duration{scenario:scan_outbound}: p(95)<500` | 全部业务请求 95 分位 < 500 ms |
| `http_req_duration{name:*}: p(95)<500` | 每个接口分别满足 |
| `checks: rate==1` | 所有响应断言通过（code=0、状态 COMPLETED 等） |
| `czt_biz_errors: count==0` | 业务错误计数为 0 |
| `czt_outbound_success: rate==1` | 领用成功率 100% |

`conclusion.txt` 示例：

```
==================== 材智通 压测结论 ====================
目标: https://localhost:8443   并发: 100 VU   稳态时长: 15m
总请求: xxxxx   吞吐: xxx req/s   完成领用迭代: xxxxx
错误率: 0.000%   (要求 0)
p95 响应: xx.x ms   (要求 < 500 ms)
  scan/resolve p95=..  check p95=..  outbound p95=..  transactions p95=..
业务错误数: 0
结论: ✅ 通过 (全部阈值满足)
```

> 说明：验收口径以 p95 为准（k6 惯例）；`summary.json` 中同时给出 p99 与 max，便于在报告中如实呈现长尾。

## 常见问题与调优

| 现象 | 可能原因 | 处理 |
|---|---|---|
| setup 报“管理员登录失败” | 密码已修改 / 账号锁定 | `PASSWORD=新密码`；锁定 10 分钟后重试 |
| 大量 `4001 库存不足` | 备货未成功或并发扣同一批次 | 查看 setup 日志；确认 `/stock/inbound` 可用 |
| 大量 `4002` | 限额参数未放宽 | 检查 `/system/configs` 是否允许管理员修改 |
| p95 超标、`outbound_submit` 最慢 | 同批次行锁竞争 / 连接池不足 | 增加压测材料数（`LT_ITEM_COUNT`）、调大 `DB_POOL_MAX`(30→50) 与 `PG_MAX_CONNECTIONS`；确认 `idx_batch_item_active` 等索引生效 |
| 5xx / 连接重置 | 后端 OOM 或 Nginx 连接数 | 提高 `BACKEND_MEM_LIMIT`；查看 `make logs S=backend`；Nginx 已配 `worker_connections 4096`、upstream `keepalive 64` |
| macOS 上 k6 容器访问不到 localhost | Docker Desktop 网络隔离 | 使用 `run.sh`（已自动改写为 `host.docker.internal`） |

观察手段：`docker stats`、`make logs S=backend`、Nginx 访问日志中的 `rt=`/`urt=` 字段（`deploy/data/nginx-logs/access.log`）、PostgreSQL 慢查询日志（compose 已设置 `log_min_duration_statement=500`）。

## 实测结果（2026-11-10，单台 Mac / Docker Desktop，压测工具与服务同机）

| 场景 | 请求数 | 吞吐 | 错误率 | p95 |
|---|---|---|---|---|
| 100 VU × 15 分钟，20 种材料 | 860,604 | 905 req/s | 0% | 49.9 ms |
| 100 VU × 3 分钟，5 种材料（极端热点） | 176,154 | 764 req/s | 0% | 73.5 ms |

各步骤 p95：扫码解析 42.8ms、预检 41.6ms、提交领用 63.2ms、我的流水 50.2ms。压测后核对：材料总库存 = 批次合计、无负库存、
项目/月度聚合与流水实时汇总一致、领用单数 = 审计记录数。

查询接口基准（`api-bench.py`，64 万流水/单据/审计日志）优化前后对比见 [results-api-bench.md](results-api-bench.md)：
96 个读接口 p95 中位数 29ms → 7ms；经费对应表预览 1395ms → 112ms，审计“仅看失败” 449ms → 6ms，项目列表 268ms → 5ms。

> 注意：同机运行的其他程序会显著影响结果（实测宿主机负载 25+ 时 p95 可劣化数倍），正式验收请在独立服务器上执行。
