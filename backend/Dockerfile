# syntax=docker/dockerfile:1.7
# =====================================================================
# 材智通 后端镜像 (Spring Boot 3.5 / Java 21)
#   构建: docker build -t caizhitong/backend:local backend/
#   可选构建参数:
#     MAVEN_MIRROR_URL  校园网/内网可指定 Maven 镜像, 例如 https://maven.aliyun.com/repository/public
#     SKIP_TESTS        默认 true(镜像构建不跑测试, 测试在 CI test 阶段完成)
# =====================================================================

# ---------- 阶段 1: 构建 ----------
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /workspace

ARG MAVEN_MIRROR_URL=""
# 若指定了镜像地址则生成 settings.xml, 否则使用 Maven 中央仓库
RUN if [ -n "$MAVEN_MIRROR_URL" ]; then \
      mkdir -p /root/.m2 && printf '%s\n' \
        '<settings><mirrors><mirror><id>custom</id><mirrorOf>*</mirrorOf>' \
        "<url>${MAVEN_MIRROR_URL}</url>" \
        '</mirror></mirrors></settings>' > /root/.m2/settings.xml; \
    fi

# 先只复制 pom.xml 预拉取依赖: pom 不变时该层命中缓存, 修改业务代码无需重新下载依赖
COPY pom.xml .
RUN mvn -B -q dependency:go-offline -DexcludeReactor=true || mvn -B -q dependency:resolve

COPY src ./src
ARG SKIP_TESTS=true
RUN mvn -B -q package -DskipTests=${SKIP_TESTS} \
    # Spring Boot 3.3+ 推荐的分层解压方式(替代旧的 layertools), 依赖层与应用层分离以提升镜像层复用
    && java -Djarmode=tools -jar target/caizhitong-server.jar extract --layers --destination /workspace/extracted \
    && mkdir -p /workspace/extracted/dependencies /workspace/extracted/spring-boot-loader \
                /workspace/extracted/snapshot-dependencies /workspace/extracted/application

# ---------- 阶段 2: PostgreSQL 15 客户端来源 ----------
# Alpine 3.22+ 仓库已移除 postgresql15-client; 新版 pg_dump(17/18) 产生的 -Fc 归档 PG15 的 pg_restore 无法读取。
# 因此直接从与运行时同为 Alpine 的官方 postgres:15-alpine 复制 15.x 客户端, 保证备份文件与数据库主版本一致。
FROM postgres:15-alpine AS pgclient

# ---------- 阶段 3: 运行 ----------
FROM eclipse-temurin:21-jre-alpine AS runtime

LABEL org.opencontainers.image.title="caizhitong-backend" \
      org.opencontainers.image.description="材智通 智慧材料库数字化管理系统 后端服务" \
      org.opencontainers.image.vendor="材智通开发团队"

# pg_dump/pg_restore/psql 15.x 及 libpq
COPY --from=pgclient /usr/local/lib/libpq.so.5* /usr/local/lib/
COPY --from=pgclient /usr/local/bin/pg_dump /usr/local/bin/pg_dumpall /usr/local/bin/pg_restore /usr/local/bin/psql /usr/local/bin/

# tzdata: 时区; krb5/ldap/edit/ncurses/zlib/openssl: libpq 与 psql 的运行依赖;
# fontconfig + 字体: PDF/标签中文渲染兜底 (业务也可通过 REPORT_FONT_PATH 指定字体)
ARG INSTALL_CJK_FONT=false
RUN apk add --no-cache tzdata fontconfig ttf-dejavu \
        krb5-libs libldap libedit ncurses-libs zlib libssl3 libcrypto3 lz4-libs zstd-libs \
    && if [ "$INSTALL_CJK_FONT" = "true" ]; then apk add --no-cache font-wqy-zenhei || true; fi \
    && cp /usr/share/zoneinfo/Asia/Shanghai /etc/localtime && echo "Asia/Shanghai" > /etc/timezone \
    && addgroup -S -g 10001 czt && adduser -S -u 10001 -G czt -h /app czt \
    && mkdir -p /app/logs /app/backups /app/data/files /app/templates /app/fonts \
    && chown -R czt:czt /app \
    && pg_dump --version && pg_restore --version && psql --version

ENV TZ=Asia/Shanghai \
    LANG=C.UTF-8 \
    SPRING_PROFILES_ACTIVE=prod \
    SERVER_PORT=8080 \
    BACKUP_DIR=/app/backups \
    STORAGE_LOCAL_DIR=/app/data/files \
    JAVA_OPTS="-XX:MaxRAMPercentage=75 -XX:InitialRAMPercentage=50 -XX:+UseG1GC -XX:+ExitOnOutOfMemoryError -Duser.timezone=Asia/Shanghai -Dfile.encoding=UTF-8 -Djava.security.egd=file:/dev/./urandom"

WORKDIR /app
# 分层复制: 变化频率 低 → 高
COPY --from=build --chown=czt:czt /workspace/extracted/dependencies/ ./
COPY --from=build --chown=czt:czt /workspace/extracted/spring-boot-loader/ ./
COPY --from=build --chown=czt:czt /workspace/extracted/snapshot-dependencies/ ./
COPY --from=build --chown=czt:czt /workspace/extracted/application/ ./

USER czt:czt
EXPOSE 8080
VOLUME ["/app/logs", "/app/backups", "/app/data/files"]

# 存活探针: actuator health(liveness 组), 启动期留 90s 给 Flyway 迁移
HEALTHCHECK --interval=15s --timeout=5s --start-period=90s --retries=5 \
  CMD wget -q -O /dev/null http://127.0.0.1:${SERVER_PORT}/actuator/health/liveness || exit 1

# 使用 sh -c 以便展开 JAVA_OPTS; exec 保证 java 为 PID 1, 可收到 SIGTERM 实现优雅停机
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/caizhitong-server.jar \"$@\"", "--"]
