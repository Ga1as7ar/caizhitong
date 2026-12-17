# syntax=docker/dockerfile:1.7
# =====================================================================
# 材智通 前端镜像 (React + Vite + PWA → Nginx)
#   构建: docker build -t caizhitong/frontend:local frontend/
#   可选构建参数:
#     NPM_REGISTRY  内网/国内可指定 npm 镜像, 例如 https://registry.npmmirror.com
# =====================================================================

# ---------- 阶段 1: 构建 ----------
FROM node:22-alpine AS build
WORKDIR /app
ENV PNPM_HOME=/pnpm \
    PATH=/pnpm:$PATH \
    CI=true
ARG NPM_REGISTRY=""
# pnpm 11 默认启用 minimumReleaseAge(新发布 <1 天的包拒绝安装)的供应链保护。
# 依赖版本已由提交的 pnpm-lock.yaml 冻结(--frozen-lockfile), 与团队本地配置(0)保持一致以免锁文件刚更新时构建失败;
# 对供应链要求更严格的环境可传 --build-arg PNPM_MIN_RELEASE_AGE=1440 (分钟)。
ARG PNPM_MIN_RELEASE_AGE=0
# 通过 corepack 启用 pnpm (版本与本地开发一致的 v11 系列)
RUN corepack enable && corepack prepare pnpm@11 --activate

# 先复制锁文件安装依赖, 充分利用层缓存
COPY package.json pnpm-lock.yaml pnpm-workspace.yaml .npmrc ./
RUN --mount=type=cache,id=pnpm-store,target=/pnpm/store \
    if [ -n "$NPM_REGISTRY" ]; then pnpm config set registry "$NPM_REGISTRY"; fi \
    && pnpm install --frozen-lockfile --config.minimum-release-age=${PNPM_MIN_RELEASE_AGE}

COPY . .
RUN pnpm build

# ---------- 阶段 2: 运行 ----------
FROM nginx:1.27-alpine AS runtime
LABEL org.opencontainers.image.title="caizhitong-frontend" \
      org.opencontainers.image.description="材智通 前端(PWA) + Nginx 反向代理/HTTPS 终结"

RUN apk add --no-cache tzdata openssl \
    && cp /usr/share/zoneinfo/Asia/Shanghai /etc/localtime && echo "Asia/Shanghai" > /etc/timezone \
    && rm -f /etc/nginx/conf.d/default.conf \
    && mkdir -p /etc/nginx/certs

# 模板变量默认值 (官方入口脚本 20-envsubst-on-templates.sh 仅替换已定义的变量, $host 等 Nginx 变量不受影响)
ENV TZ=Asia/Shanghai \
    BACKEND_UPSTREAM=backend:8080 \
    HTTPS_PUBLIC_PORT=443 \
    SERVER_NAME=_
COPY nginx/nginx.conf /etc/nginx/nginx.conf
COPY nginx/default.conf /etc/nginx/templates/default.conf.template
COPY nginx/security-headers.conf /etc/nginx/snippets/security-headers.conf
COPY nginx/docker-entrypoint.d/10-ensure-cert.sh /docker-entrypoint.d/10-ensure-cert.sh
RUN chmod +x /docker-entrypoint.d/10-ensure-cert.sh
COPY --from=build /app/dist /usr/share/nginx/html

EXPOSE 80 443
# 健康检查走 HTTP 80 的 /healthz (不跳转 HTTPS)
HEALTHCHECK --interval=15s --timeout=3s --start-period=10s --retries=3 \
  CMD wget -q -O /dev/null http://127.0.0.1/healthz || exit 1
