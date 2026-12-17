#!/usr/bin/env bash
# =====================================================================
# 生成 HTTPS 自签证书 (供局域网/手机扫码演示; 浏览器摄像头 API 要求安全上下文 HTTPS)
#   用法: deploy/certs/gen-self-signed.sh [额外域名或IP ...]
#   产物: deploy/certs/ca.crt ca.key (本地根 CA, 手机安装信任它即可)
#         deploy/certs/server.crt server.key (由该 CA 签发, Nginx 使用)
#   SAN 自动包含: localhost, 127.0.0.1, ::1, 本机主机名, 本机全部局域网 IPv4 地址, 以及命令行参数
#   有效期: CA 10 年 / 服务器证书 825 天 (iOS 要求服务器证书 ≤ 825 天)
#   重复执行: 复用已有 CA, 仅重新签发服务器证书(IP 变化后重跑即可, 手机无需重新信任)
#   更推荐: 若已安装 mkcert, 可执行 `mkcert -install && mkcert -cert-file server.crt -key-file server.key localhost 127.0.0.1 <局域网IP>`
# =====================================================================
set -euo pipefail

DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$DIR"

command -v openssl >/dev/null || { echo "需要 openssl" >&2; exit 1; }

# ---------- 收集 SAN ----------
declare -a DNS_NAMES=("localhost")
declare -a IPS=("127.0.0.1" "::1")

HOST_NAME="$(hostname 2>/dev/null || true)"
# 某些网络环境下 hostname 返回 IP, 这种情况不作为 DNS 名称
if [[ -n "$HOST_NAME" && ! "$HOST_NAME" =~ ^[0-9.]+$ ]]; then
  DNS_NAMES+=("$HOST_NAME")
  [[ "$HOST_NAME" != *.local ]] && DNS_NAMES+=("${HOST_NAME%%.*}.local")
fi

detect_ips() {
  if command -v ip >/dev/null 2>&1; then
    ip -4 -o addr show scope global 2>/dev/null | awk '{print $4}' | cut -d/ -f1
  elif command -v ifconfig >/dev/null 2>&1; then
    ifconfig 2>/dev/null | awk '/inet / && $2 != "127.0.0.1" {print $2}' | sed 's/addr://'
  elif command -v hostname >/dev/null 2>&1; then
    hostname -I 2>/dev/null | tr ' ' '\n'
  fi
}
while read -r ipaddr; do
  [[ -n "$ipaddr" ]] && IPS+=("$ipaddr")
done < <(detect_ips | sort -u)

for extra in "$@"; do
  if [[ "$extra" =~ ^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+$ || "$extra" == *:* ]]; then
    IPS+=("$extra")
  else
    DNS_NAMES+=("$extra")
  fi
done

SAN=""
for d in $(printf '%s\n' "${DNS_NAMES[@]}" | awk '!seen[$0]++'); do SAN+="DNS:${d},"; done
for i in $(printf '%s\n' "${IPS[@]}" | awk '!seen[$0]++'); do SAN+="IP:${i},"; done
SAN="${SAN%,}"

# ---------- 根 CA (复用) ----------
if [[ ! -s ca.key || ! -s ca.crt ]]; then
  echo ">> 生成本地根 CA (ca.crt, 有效期 10 年)"
  openssl req -x509 -nodes -newkey rsa:3072 -sha256 -days 3650 \
    -subj "/C=CN/O=Caizhitong Dev CA/CN=Caizhitong Local Root CA" \
    -addext "basicConstraints=critical,CA:TRUE" \
    -addext "keyUsage=critical,keyCertSign,cRLSign" \
    -keyout ca.key -out ca.crt >/dev/null 2>&1
  chmod 600 ca.key
else
  echo ">> 复用已存在的根 CA: $DIR/ca.crt"
fi

# ---------- 服务器证书 ----------
echo ">> 签发服务器证书, SAN = $SAN"
EXT_FILE="$(mktemp)"
trap 'rm -f "$EXT_FILE" server.csr ca.srl' EXIT
cat >"$EXT_FILE" <<EOF
basicConstraints=CA:FALSE
keyUsage=critical,digitalSignature,keyEncipherment
extendedKeyUsage=serverAuth
subjectAltName=${SAN}
EOF

openssl req -new -nodes -newkey rsa:2048 -sha256 \
  -subj "/C=CN/O=Caizhitong/CN=localhost" \
  -keyout server.key -out server.csr >/dev/null 2>&1
openssl x509 -req -in server.csr -CA ca.crt -CAkey ca.key -CAcreateserial \
  -days 825 -sha256 -extfile "$EXT_FILE" -out server.crt >/dev/null 2>&1
# 证书链: 服务器证书 + CA, 部分安卓浏览器需要完整链
cat ca.crt >> server.crt
chmod 644 server.crt ca.crt
chmod 600 server.key
# Nginx 容器以 root 读取证书后降权, 600 即可

echo ""
echo "✅ 完成:"
echo "   服务器证书: $DIR/server.crt"
echo "   服务器私钥: $DIR/server.key"
echo "   根 CA 证书: $DIR/ca.crt   ← 手机/电脑安装并信任此文件后访问不再告警"
echo ""
echo "局域网访问地址 (HTTPS 端口默认 8443):"
for i in $(printf '%s\n' "${IPS[@]}" | awk '!seen[$0]++'); do
  [[ "$i" == "127.0.0.1" || "$i" == "::1" ]] && continue
  echo "   https://$i:8443"
done
openssl x509 -in server.crt -noout -subject -enddate
