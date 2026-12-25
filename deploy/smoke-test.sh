#!/usr/bin/env bash
# Smoke test nghiệp vụ end-to-end qua API Gateway (dùng sau deploy; thất bại => exit 1 => rollback).
# Luồng: tạo bệnh nhân + bác sĩ + ca làm việc → xem giờ trống → đặt lịch (idempotency + chống trùng)
#        → xác nhận → ghi nhận khám → (bất đồng bộ qua RabbitMQ) hóa đơn tự sinh → thanh toán → thông báo.
# Dùng qua TLS proxy: GATEWAY_API_KEY=... GATEWAY_USER_TOKEN_SECRET=... \
#   ./deploy/smoke-test.sh --tls https://hospital.example.com
# Dùng HTTP loopback (chỉ local hoặc từ deploy.sh trên VPS): ./deploy/smoke-test.sh --local-http
# Có thể đặt SMOKE_BASE_URL=https://hospital.example.com thay cho đối số --tls.
# SMOKE_SECURITY_CHECKS=false bỏ RBAC/chồng lấn (chỉ dùng khi rollback về bản cũ).
# Mọi request mang cùng X-Correlation-Id để tra log trên Kibana.
set -euo pipefail

usage() {
  echo "Usage: $0 [--tls https://host | --local-http | https://host | http://127.0.0.1:8080]"
}

BASE_URL="${SMOKE_BASE_URL:-}"
if [ "$#" -gt 0 ]; then
  case "$1" in
    --tls)
      [ "$#" -ge 2 ] || { usage >&2; exit 2; }
      BASE_URL="$2"
      [[ "$BASE_URL" == https://* ]] || { echo "--tls yêu cầu URL https://" >&2; exit 2; }
      shift 2
      ;;
    --local-http)
      BASE_URL="http://127.0.0.1:${GATEWAY_PORT:-8080}"
      shift
      ;;
    --help|-h)
      usage
      exit 0
      ;;
    http://*|https://*)
      BASE_URL="$1"
      shift
      ;;
    *)
      usage >&2
      exit 2
      ;;
  esac
fi
[ "$#" -eq 0 ] || { usage >&2; exit 2; }
BASE_URL="${BASE_URL:-http://127.0.0.1:${GATEWAY_PORT:-8080}}"
while [[ "$BASE_URL" == */ ]]; do BASE_URL="${BASE_URL%/}"; done
case "$BASE_URL" in
  https://*) ;;
  http://127.0.0.1:*|http://localhost:*) ;;
  http://*) echo "Từ chối HTTP không-loopback; dùng HTTPS proxy hoặc --local-http." >&2; exit 2 ;;
  *) echo "BASE_URL phải bắt đầu bằng http:// hoặc https://" >&2; exit 2 ;;
esac
API_KEY="${GATEWAY_API_KEY:?Thiếu GATEWAY_API_KEY}"
: "${GATEWAY_USER_TOKEN_SECRET:?Thiếu GATEWAY_USER_TOKEN_SECRET}"
SECURITY_CHECKS="${SMOKE_SECURITY_CHECKS:-true}"
ISSUE_TOKEN="$(dirname "${BASH_SOURCE[0]}")/issue-token.sh"
RUN_ID="smoke-$(date +%s)-$RANDOM"
WAIT_SECONDS="${SMOKE_WAIT_SECONDS:-40}"
BODY="$(mktemp)"
trap 'rm -f "$BODY"' EXIT

for tool in curl jq openssl; do
  command -v "$tool" >/dev/null || { echo "Thiếu công cụ: $tool" >&2; exit 2; }
done

fail() { echo "SMOKE FAIL [${RUN_ID}]: $*" >&2; [ -s "$BODY" ] && { echo "--- response body ---" >&2; cat "$BODY" >&2; echo >&2; }; exit 1; }
step() { echo "• $*"; }

# call METHOD PATH EXPECTED_STATUS [JSON_BODY] [IDEMPOTENCY_KEY]
call() {
  local method="$1" path="$2" expected="$3" data="${4:-}" idem="${5:-}"
  local args=(-sS -m 15 -o "$BODY" -w '%{http_code}' -X "$method" "${BASE_URL}${path}"
              -H "X-Correlation-Id: ${RUN_ID}" -H 'Accept: application/json')
  args+=(-H "X-Api-Key: ${API_KEY}" -H "Authorization: Bearer ${TOKEN}")
  [ -n "$idem" ] && args+=(-H "Idempotency-Key: ${idem}")
  [ -n "$data" ] && args+=(-H 'Content-Type: application/json' -d "$data")
  local status
  status="$(curl "${args[@]}")" || fail "$method $path: không kết nối được tới gateway"
  [ "$status" = "$expected" ] || fail "$method $path: mong đợi HTTP $expected nhưng nhận $status"
}

# poll_until DESCRIPTION PATH JQ_EXPR  — gọi GET lặp lại tới khi biểu thức jq trả về true.
poll_until() {
  local what="$1" path="$2" expr="$3" i
  for ((i = 0; i < WAIT_SECONDS; i++)); do
    call GET "$path" 200
    if jq -e "$expr" "$BODY" >/dev/null; then return 0; fi
    sleep 1
  done
  fail "hết ${WAIT_SECONDS}s chờ: ${what}"
}

TOKEN="$("$ISSUE_TOKEN" ADMIN)"

# expect_status EXPECTED PATH [curl-args...]  — gọi GET với đúng các header được truyền vào.
expect_status() {
  local expected="$1" path="$2" status
  shift 2
  status="$(curl -sS -m 15 -o "$BODY" -w '%{http_code}' -H "X-Correlation-Id: ${RUN_ID}" "$@" "${BASE_URL}${path}")" \
    || fail "GET $path: không kết nối được tới gateway"
  [ "$status" = "$expected" ] || fail "GET $path: mong đợi HTTP $expected nhưng nhận $status"
}

step "Thiếu / sai X-Api-Key → 401"
expect_status 401 /api/patients -H "Authorization: Bearer ${TOKEN}"
expect_status 401 /api/patients -H "Authorization: Bearer ${TOKEN}" -H "X-Api-Key: wrong-${RANDOM}"
if [ "$SECURITY_CHECKS" = "true" ]; then
  step "Thiếu token, hoặc tự gắn X-User-Role → 401"
  expect_status 401 /api/patients -H "X-Api-Key: ${API_KEY}"
  expect_status 401 /api/patients -H "X-Api-Key: ${API_KEY}" -H 'X-User-Role: ADMIN'
fi

TARGET_DATE="$(date -d '+2 days' +%F)"
TARGET_DOW="$(date -d '+2 days' +%u)"   # 1=Thứ Hai ... 7=Chủ Nhật (khớp ISO của java.time.DayOfWeek)
# Số điện thoại ngẫu nhiên để chạy lặp lại không đụng ràng buộc unique.
phone() { printf '09%08d' $((RANDOM * 32768 + RANDOM)); }

step "Tạo bệnh nhân (2)"
call POST /api/patients 201 "{\"fullName\":\"SMOKE Benh Nhan A\",\"dateOfBirth\":\"1990-01-01\",\"gender\":\"MALE\",\"phone\":\"$(phone)\"}"
PATIENT_A="$(jq -r .id "$BODY")"
call POST /api/patients 201 "{\"fullName\":\"SMOKE Benh Nhan B\",\"dateOfBirth\":\"1992-02-02\",\"gender\":\"FEMALE\",\"phone\":\"$(phone)\"}"
PATIENT_B="$(jq -r .id "$BODY")"

step "Tạo bác sĩ + ca làm việc cho ngày ${TARGET_DATE}"
call POST /api/doctors 201 '{"fullName":"SMOKE Bac Si","specialty":"Smoke Test","consultationFee":150000}'
DOCTOR="$(jq -r .id "$BODY")"
call POST "/api/doctors/${DOCTOR}/schedules" 201 "{\"dayOfWeek\":${TARGET_DOW},\"startTime\":\"08:00\",\"endTime\":\"11:00\",\"slotMinutes\":30}"

step "Lấy khung giờ trống"
call GET "/api/appointments/available-slots?doctorId=${DOCTOR}&date=${TARGET_DATE}" 200
SLOT="$(jq -r '.[0].start // empty' "$BODY")"
[ -n "$SLOT" ] || fail "bác sĩ không có khung giờ trống"

step "Đặt lịch (Idempotency-Key)"
KEY="${RUN_ID}-book-1"
APPT_REQ="{\"patientId\":\"${PATIENT_A}\",\"doctorId\":\"${DOCTOR}\",\"slotStart\":\"${SLOT}\",\"reason\":\"SMOKE\"}"
call POST /api/appointments 201 "$APPT_REQ" "$KEY"
APPT="$(jq -r .id "$BODY")"

step "Gửi lại cùng Idempotency-Key → phải nhận đúng lịch cũ"
call POST /api/appointments 201 "$APPT_REQ" "$KEY"
[ "$(jq -r .id "$BODY")" = "$APPT" ] || fail "idempotency: tạo ra lịch hẹn thứ hai"

step "Chống đặt trùng: bệnh nhân khác, key khác, cùng khung giờ → 409"
call POST /api/appointments 409 "{\"patientId\":\"${PATIENT_B}\",\"doctorId\":\"${DOCTOR}\",\"slotStart\":\"${SLOT}\"}" "${RUN_ID}-book-2"
[ "$(jq -r .code "$BODY")" = "SLOT_ALREADY_BOOKED" ] || fail "mã lỗi không phải SLOT_ALREADY_BOOKED"

step "Khung giờ đã đặt không còn trong danh sách trống"
call GET "/api/appointments/available-slots?doctorId=${DOCTOR}&date=${TARGET_DATE}" 200
jq -e --arg s "$SLOT" 'map(.start) | index($s) | not' "$BODY" >/dev/null || fail "slot đã đặt vẫn hiển thị là trống"

step "Xác nhận lịch"
call POST "/api/appointments/${APPT}/confirm" 200
[ "$(jq -r .status "$BODY")" = "CONFIRMED" ] || fail "lịch chưa ở trạng thái CONFIRMED"

step "Ghi nhận kết quả khám (phát sự kiện examination.completed)"
call POST /api/examinations 201 "{\"appointmentId\":\"${APPT}\",\"symptoms\":\"SMOKE\",\"diagnosis\":\"SMOKE\",\"prescription\":\"SMOKE\",\"serviceFee\":150000}"
EXAM="$(jq -r .id "$BODY")"

step "Chờ hóa đơn tự sinh qua RabbitMQ"
poll_until "hóa đơn của lần khám ${EXAM}" "/api/invoices?examinationId=${EXAM}" '.totalElements == 1'
INVOICE="$(jq -r '.content[0].id' "$BODY")"

step "Thanh toán (2 lần để kiểm tra idempotent)"
call POST "/api/invoices/${INVOICE}/pay" 200 '{"method":"CASH"}'
call POST "/api/invoices/${INVOICE}/pay" 200 '{"method":"CASH"}'
[ "$(jq -r .status "$BODY")" = "PAID" ] || fail "hóa đơn chưa PAID"

step "Chờ lịch hẹn chuyển COMPLETED (consumer của appointment-service)"
poll_until "lịch hẹn ${APPT} COMPLETED" "/api/appointments/${APPT}" '.status == "COMPLETED"'

if [ "$SECURITY_CHECKS" = "true" ]; then
  step "RBAC: bệnh nhân A chỉ thấy dữ liệu của mình"
  ADMIN_TOKEN="$TOKEN"
  TOKEN="$("$ISSUE_TOKEN" PATIENT "$PATIENT_A")"
  call GET /api/patients 200
  jq -e --arg p "$PATIENT_A" '.totalElements == 1 and .content[0].id == $p' "$BODY" >/dev/null \
    || fail "PATIENT thấy hồ sơ của người khác"
  call GET "/api/appointments?patientId=${PATIENT_B}" 403
  call GET "/api/invoices?patientId=${PATIENT_B}" 403
  call GET "/api/patients/${PATIENT_B}" 403
  TOKEN="$ADMIN_TOKEN"

  step "Chồng lấn một phần [start, end): lịch 30 phút chặn lịch 60 phút của bác sĩ khác → 409"
  call GET "/api/appointments/available-slots?doctorId=${DOCTOR}&date=${TARGET_DATE}" 200
  SLOT_B="$(jq -r '.[0].start // empty' "$BODY")"   # 08:30 (08:00 đã đặt)
  [ -n "$SLOT_B" ] || fail "không còn khung giờ trống"
  call POST /api/appointments 201 "{\"patientId\":\"${PATIENT_B}\",\"doctorId\":\"${DOCTOR}\",\"slotStart\":\"${SLOT_B}\"}" "${RUN_ID}-book-3"
  call POST /api/doctors 201 '{"fullName":"SMOKE Bac Si 2","specialty":"Smoke Test","consultationFee":150000}'
  DOCTOR_2="$(jq -r .id "$BODY")"
  call POST "/api/doctors/${DOCTOR_2}/schedules" 201 "{\"dayOfWeek\":${TARGET_DOW},\"startTime\":\"08:00\",\"endTime\":\"10:00\",\"slotMinutes\":60}"
  call POST /api/appointments 409 "{\"patientId\":\"${PATIENT_B}\",\"doctorId\":\"${DOCTOR_2}\",\"slotStart\":\"${SLOT}\"}" "${RUN_ID}-book-4"
  [ "$(jq -r .code "$BODY")" = "PATIENT_SLOT_CONFLICT" ] || fail "mã lỗi không phải PATIENT_SLOT_CONFLICT"
fi

step "Chờ thông báo (đặt lịch, xác nhận, kết quả khám, hóa đơn, thanh toán)"
poll_until "đủ 5 thông báo cho bệnh nhân" "/api/notifications?patientId=${PATIENT_A}" '.totalElements >= 5'

echo "SMOKE OK [${RUN_ID}] — tra log trên Kibana: correlationId : \"${RUN_ID}\""
