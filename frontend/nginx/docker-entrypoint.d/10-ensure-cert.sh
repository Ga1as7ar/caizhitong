#!/bin/sh
# 证书兜底: 若未挂载 /etc/nginx/certs/server.crt|server.key, 自动生成一张临时自签证书, 保证容器可启动。
# 生产/演示请使用 deploy/certs/gen-self-signed.sh 或正式证书替换。
set -eu
CERT_DIR=/etc/nginx/certs
CRT="$CERT_DIR/server.crt"
KEY="$CERT_DIR/server.key"

if [ -s "$CRT" ] && [ -s "$KEY" ]; then
  echo "[czt] 使用挂载的 TLS 证书: $CRT"
  exit 0
fi

# 证书目录以只读方式挂载且缺证书时无法兜底, 明确报错退出
if ! touch "$CERT_DIR/.w" 2>/dev/null; then
  echo "[czt] 警告: $CERT_DIR 不可写且缺少证书, 请在宿主机执行 deploy/certs/gen-self-signed.sh" >&2
  exit 1
fi
rm -f "$CERT_DIR/.w"

echo "[czt] 未找到 TLS 证书, 生成临时自签证书 (CN=localhost, 有效期 30 天)"
openssl req -x509 -nodes -newkey rsa:2048 -days 30 \
  -subj "/CN=localhost/O=Caizhitong-Temp" \
  -addext "subjectAltName=DNS:localhost,IP:127.0.0.1" \
  -keyout "$KEY" -out "$CRT" >/dev/null 2>&1
chmod 600 "$KEY"
