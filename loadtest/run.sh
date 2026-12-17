#!/usr/bin/env bash
# =====================================================================
# 运行 k6 压测 (本机安装了 k6 则直接用, 否则使用 grafana/k6 Docker 镜像)
#   loadtest/run.sh                         # 100 VU × 15 分钟 (正式验收)
#   DURATION=1m VUS=10 loadtest/run.sh      # 冒烟
#   BASE_URL=https://192.168.1.20:8443 loadtest/run.sh
# 结果: loadtest/results/<时间戳>/summary.json + conclusion.txt + k6.log
# =====================================================================
set -euo pipefail

DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
export BASE_URL="${BASE_URL:-https://localhost:8443}"
export VUS="${VUS:-100}"
export DURATION="${DURATION:-15m}"
export RAMP="${RAMP:-30s}"
export STUDENTS="${STUDENTS:-50}"
export ADMIN="${ADMIN:-admin}"
export PASSWORD="${PASSWORD:-Admin@123}"
export THINK_MS="${THINK_MS:-300}"
export P95_MS="${P95_MS:-500}"
K6_IMAGE="${K6_IMAGE:-grafana/k6:latest}"

TS="$(date +%Y%m%d-%H%M%S)"
RESULT_HOST_DIR="$DIR/results/$TS"
mkdir -p "$RESULT_HOST_DIR"

echo ">> 压测目标 $BASE_URL  VU=$VUS  DURATION=$DURATION  结果目录 $RESULT_HOST_DIR"

# 预检: 服务可达
if command -v curl >/dev/null 2>&1; then
  if ! curl -ksf -o /dev/null "$BASE_URL/actuator/health"; then
    echo "!! 无法访问 $BASE_URL/actuator/health, 请先启动服务 (make up)" >&2
    exit 2
  fi
fi

set +e
if command -v k6 >/dev/null 2>&1; then
  RESULT_DIR="$RESULT_HOST_DIR" k6 run --insecure-skip-tls-verify "$DIR/scan-outbound.js" 2>&1 | tee "$RESULT_HOST_DIR/k6.log"
  rc=${PIPESTATUS[0]}
else
  # --network host: Linux 下容器可直接访问宿主机 localhost:8443。
  # macOS/Windows Docker Desktop 的 host 网络不等同宿主机, 自动改写为 host.docker.internal。
  DOCKER_BASE_URL="$BASE_URL"
  NET_ARGS=(--network host)
  if [[ "$(uname -s)" != "Linux" ]]; then
    DOCKER_BASE_URL="${BASE_URL/localhost/host.docker.internal}"
    DOCKER_BASE_URL="${DOCKER_BASE_URL/127.0.0.1/host.docker.internal}"
    NET_ARGS=(--add-host host.docker.internal:host-gateway)
  fi
  docker run --rm -i "${NET_ARGS[@]}" \
    -e BASE_URL="$DOCKER_BASE_URL" -e VUS -e DURATION -e RAMP -e STUDENTS -e ADMIN -e PASSWORD -e THINK_MS -e P95_MS -e ITEMS \
    ${LT_PASSWORD:+-e LT_PASSWORD} \
    -e RESULT_DIR=/results \
    -v "$DIR:/scripts:ro" -v "$RESULT_HOST_DIR:/results" \
    "$K6_IMAGE" run --insecure-skip-tls-verify /scripts/scan-outbound.js 2>&1 | tee "$RESULT_HOST_DIR/k6.log"
  rc=${PIPESTATUS[0]}
fi
set -e

echo ""
echo "结果目录: $RESULT_HOST_DIR"
case "$rc" in
  0) echo "✅ 压测通过 (退出码 0)";;
  99) echo "❌ 阈值未满足 (k6 退出码 99)";;
  *) echo "❌ 压测异常退出 (退出码 $rc)";;
esac
exit "$rc"
