#!/usr/bin/env bash
# Chạy TRÊN server production (được GitHub Actions gọi qua SSH). Cũng dùng được thủ công.
#   ./deploy/deploy.sh deploy <image-tag>    Triển khai tag; smoke test lỗi → tự rollback về tag trước, exit 1
#   ./deploy/deploy.sh rollback [image-tag]  Quay về tag chỉ định (mặc định: tag trước đó)
#   ./deploy/deploy.sh status                In tag đang chạy + lịch sử release
# Yêu cầu: docker compose v2, curl, jq, openssl; file .env cùng thư mục gốc (xem .env.vps.example); đã docker login ghcr.io.
set -euo pipefail

APP_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$APP_DIR"

export COMPOSE_FILE="${COMPOSE_FILE:-docker-compose.yml:docker-compose.observability.yml}"
CORE_SERVICES=(rabbitmq patient-service doctor-service appointment-service examination-service billing-service notification-service api-gateway)
WAIT_TIMEOUT="${WAIT_TIMEOUT:-300}"
CURRENT_FILE=".deployed_tag"
PREVIOUS_FILE=".previous_tag"
HISTORY_FILE="releases.log"

log() { printf '%s [deploy] %s\n' "$(date -u +%FT%TZ)" "$*"; }
record() { printf '%s %s %s\n' "$(date -u +%FT%TZ)" "$1" "$2" >> "$HISTORY_FILE"; }

preflight() {
  [ -f .env ] || { log "Thiếu file .env (VPS: sao chép từ .env.vps.example)"; exit 2; }
  for tool in docker curl jq openssl; do
    command -v "$tool" >/dev/null || { log "Thiếu công cụ: $tool"; exit 2; }
  done
  docker compose version >/dev/null || { log "Cần docker compose v2"; exit 2; }
  "$APP_DIR/deploy/check-vps-capacity.sh"
  load_env_file
  validate_config
}

# Fail-closed: không triển khai khi còn placeholder, thiếu secret hoặc trỏ nhầm DB.
validate_config() {
  local errors=0 name
  local required=(IMAGE_NAMESPACE DB_HOST PATIENT_DB_PASSWORD DOCTOR_DB_PASSWORD APPOINTMENT_DB_PASSWORD
    EXAMINATION_DB_PASSWORD BILLING_DB_PASSWORD NOTIFICATION_DB_PASSWORD MONITOR_DB_PASSWORD RABBITMQ_USER
    RABBITMQ_PASSWORD GATEWAY_API_KEY GATEWAY_USER_TOKEN_SECRET INTERNAL_AUTH_SECRET ALERT_WEBHOOK_SECRET
    GRAFANA_ADMIN_PASSWORD)

  # Chỉ in tên biến, không in giá trị.
  local placeholders
  placeholders="$(grep -E '^[A-Za-z_][A-Za-z0-9_]*=.*CHANGE_ME' .env | cut -d= -f1 | tr '\n' ' ' || true)"
  if [ -n "$placeholders" ]; then
    log "LỖI: .env còn CHANGE_ME ở: ${placeholders}"
    errors=1
  fi
  for name in "${required[@]}"; do
    case "${!name:-}" in
      *[![:space:]]*) ;;
      *) log "LỖI: thiếu biến bắt buộc ${name}"; errors=1; continue ;;
    esac
    case "${!name}" in *CHANGE_ME*) log "LỖI: ${name} còn placeholder"; errors=1 ;; esac
  done
  for name in GATEWAY_USER_TOKEN_SECRET INTERNAL_AUTH_SECRET ALERT_WEBHOOK_SECRET; do
    local value="${!name:-}"
    if [ "${#value}" -lt 32 ]; then log "LỖI: ${name} phải dài tối thiểu 32 ký tự"; errors=1; fi
  done
  case "$COMPOSE_FILE" in
    *local-db*) ;;
    *) case "${DB_HOST:-}" in
         postgres|localhost|127.*|203.0.113.*)
           log "LỖI: DB_HOST=${DB_HOST} không phải PostgreSQL trên VPS (nhầm file .env local?)"; errors=1 ;;
       esac ;;
  esac
  [ "$errors" -eq 0 ] || { log "Dừng triển khai: sửa .env rồi chạy lại"; exit 2; }
  log "DB endpoint: postgresql://<role>_svc:***@${DB_HOST}:${DB_PORT:-5432}/${DB_NAME:-hospital}?sslmode=${DB_SSLMODE:-require}"
}

# Nạp .env cho smoke test (GATEWAY_API_KEY, GATEWAY_PORT...) nhưng KHÔNG ghi đè biến đã đặt sẵn trong
# môi trường (IMAGE_NAMESPACE, APP_FAULT_* do CI truyền vào phải thắng giá trị trong .env).
load_env_file() {
  local line key value
  while IFS= read -r line || [ -n "$line" ]; do
    case "$line" in ''|'#'*) continue ;; esac
    key="${line%%=*}"
    value="${line#*=}"
    if [[ "$key" =~ ^[A-Za-z_][A-Za-z0-9_]*$ ]] && [ -z "${!key+x}" ]; then
      export "$key=$value"
    fi
  done < .env
}

# Dựng lại core stack với IMAGE_TAG đã export. Chỉ core stack được "--wait"; monitoring chạy best-effort.
bring_up() {
  docker compose pull "${CORE_SERVICES[@]}"
  docker compose up -d --remove-orphans --wait --wait-timeout "$WAIT_TIMEOUT" "${CORE_SERVICES[@]}"
}

bring_up_observability() {
  if ! docker compose up -d --remove-orphans; then
    log "CẢNH BÁO: stack monitoring chưa lên hoàn toàn (không ảnh hưởng release ứng dụng)"
  fi
}

smoke() {
  GATEWAY_API_KEY="$GATEWAY_API_KEY" GATEWAY_USER_TOKEN_SECRET="$GATEWAY_USER_TOKEN_SECRET" \
    SMOKE_SECURITY_CHECKS="${SMOKE_SECURITY_CHECKS:-true}" "$APP_DIR/deploy/smoke-test.sh" --local-http
}

do_rollback() {
  local target="$1"
  log "ROLLBACK về tag ${target}"
  export IMAGE_TAG="$target"
  # Tắt mô phỏng lỗi để bản rollback chạy sạch.
  export APP_FAULT_ENABLED=false APP_FAULT_ERROR_RATE=0.0 APP_FAULT_DELAY_MS=0
  bring_up
  # Bản cũ có thể chưa có RBAC/chống chồng lấn: chỉ kiểm tra nghiệp vụ + API key khi rollback.
  if SMOKE_SECURITY_CHECKS=false smoke; then
    echo "$target" > "$CURRENT_FILE"
    record ROLLED_BACK "$target"
    log "Rollback thành công, hệ thống chạy tag ${target}"
  else
    record ROLLBACK_FAILED "$target"
    log "NGHIÊM TRỌNG: rollback về ${target} nhưng smoke test vẫn lỗi — cần xử lý thủ công"
    exit 3
  fi
}

cmd_deploy() {
  local new_tag="${1:?Thiếu image tag}"
  local previous=""
  [ -f "$CURRENT_FILE" ] && previous="$(cat "$CURRENT_FILE")"
  log "Triển khai tag ${new_tag} (tag hiện tại: ${previous:-chưa có})"
  export IMAGE_TAG="$new_tag"

  if bring_up && smoke; then
    [ -n "$previous" ] && [ "$previous" != "$new_tag" ] && echo "$previous" > "$PREVIOUS_FILE"
    echo "$new_tag" > "$CURRENT_FILE"
    record DEPLOYED "$new_tag"
    bring_up_observability
  # Keep only images referenced by running containers.  CI always publishes
  # immutable tags, so a rollback can pull its old image again if necessary.
  # This prevents successive releases from filling the 40 GB VPS disk.
  docker image prune -af >/dev/null 2>&1 || true
    log "Triển khai thành công: ${new_tag}"
    return 0
  fi

  log "Triển khai ${new_tag} THẤT BẠI — 100 dòng log gần nhất của các service:"
  docker compose logs --tail=100 "${CORE_SERVICES[@]}" 2>&1 | tail -n 400 || true
  record FAILED "$new_tag"
  if [ -n "$previous" ]; then
    do_rollback "$previous"
    log "Release ${new_tag} đã bị chặn và rollback về ${previous}"
  else
    log "Không có bản trước để rollback (lần deploy đầu tiên)"
  fi
  exit 1
}

cmd_rollback() {
  local target="${1:-}"
  if [ -z "$target" ]; then
    [ -f "$PREVIOUS_FILE" ] || { log "Không có tag trước đó để rollback"; exit 2; }
    target="$(cat "$PREVIOUS_FILE")"
  fi
  local current=""
  [ -f "$CURRENT_FILE" ] && current="$(cat "$CURRENT_FILE")"
  do_rollback "$target"
  [ -n "$current" ] && [ "$current" != "$target" ] && echo "$current" > "$PREVIOUS_FILE"
  return 0
}

cmd_status() {
  echo "Tag đang chạy : $(cat "$CURRENT_FILE" 2>/dev/null || echo '-')"
  echo "Tag trước đó  : $(cat "$PREVIOUS_FILE" 2>/dev/null || echo '-')"
  echo "--- 10 release gần nhất ---"
  tail -n 10 "$HISTORY_FILE" 2>/dev/null || echo "(chưa có)"
  docker compose ps
}

main() {
  local action="${1:-}"
  shift || true
  preflight
  case "$action" in
    deploy) cmd_deploy "$@" ;;
    rollback) cmd_rollback "$@" ;;
    status) cmd_status ;;
    *) echo "Cách dùng: $0 {deploy <tag>|rollback [tag]|status}" >&2; exit 2 ;;
  esac
}

main "$@"
