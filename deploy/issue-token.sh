#!/usr/bin/env bash
# Cấp token người dùng mô phỏng: hm1.<userId>.<ROLE>.<exp>.<HMAC-SHA256 base64url>
#   GATEWAY_USER_TOKEN_SECRET=... ./deploy/issue-token.sh <PATIENT|DOCTOR|STAFF|ADMIN> [userId] [ttl-giây, <= 86400]
# Ai có secret thì cấp được mọi vai trò: chỉ người vận hành được giữ nó.
set -euo pipefail
: "${GATEWAY_USER_TOKEN_SECRET:?Thiếu GATEWAY_USER_TOKEN_SECRET}"
role="${1:?Thiếu vai trò}"
user_id="${2:-$(cat /proc/sys/kernel/random/uuid)}"
ttl="${3:-3600}"
case "$role" in PATIENT|DOCTOR|STAFF|ADMIN) ;; *) echo "Vai trò không hợp lệ: $role" >&2; exit 2 ;; esac
payload="hm1.${user_id}.${role}.$(( $(date +%s) + ttl ))"
signature="$(printf '%s' "$payload" | openssl dgst -sha256 -hmac "$GATEWAY_USER_TOKEN_SECRET" -binary \
  | openssl base64 -A | tr '+/' '-_' | tr -d '=')"
printf '%s.%s\n' "$payload" "$signature"
