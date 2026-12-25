#!/usr/bin/env bash
# Khởi tạo MỘT LẦN trên PostgreSQL (VPS riêng): database, role riêng và schema riêng cho từng service.
# Mỗi service chỉ có quyền trên schema của chính nó → không truy cập được dữ liệu của service khác.
#
# Chạy bằng superuser:
#   export PGHOST=<ip-vps-db> PGPORT=5432 PGUSER=postgres PGPASSWORD=<mật-khẩu-superuser>
#   export PATIENT_DB_PASSWORD=... DOCTOR_DB_PASSWORD=... APPOINTMENT_DB_PASSWORD=...
#   export EXAMINATION_DB_PASSWORD=... BILLING_DB_PASSWORD=... NOTIFICATION_DB_PASSWORD=...
#   export MONITOR_DB_PASSWORD=...        # role chỉ đọc cho postgres-exporter
#   ./deploy/postgres/init-schemas.sh
# Chạy lại được nhiều lần (idempotent); đồng thời dùng để đổi mật khẩu các role.
set -euo pipefail

DB_NAME="${DB_NAME:-hospital}"
SERVICES=(patient doctor appointment examination billing notification)

require() {
  if [ -z "${!1:-}" ]; then
    echo "Thiếu biến môi trường $1" >&2
    exit 1
  fi
}
for svc in "${SERVICES[@]}"; do
  require "${svc^^}_DB_PASSWORD"
done
require MONITOR_DB_PASSWORD

# Tạo database nếu chưa có.
if ! psql -d postgres -tAc "SELECT 1 FROM pg_database WHERE datname = '${DB_NAME}'" | grep -q 1; then
  psql -d postgres -v ON_ERROR_STOP=1 -c "CREATE DATABASE \"${DB_NAME}\""
fi

# appointment-service cần btree_gist (ràng buộc EXCLUDE chống chồng lấn). Role của service không có quyền
# CREATE trên database nên superuser tạo sẵn ở đây.
psql -d "${DB_NAME}" -v ON_ERROR_STOP=1 -c "CREATE EXTENSION IF NOT EXISTS btree_gist WITH SCHEMA public"

for svc in "${SERVICES[@]}"; do
  pw_var="${svc^^}_DB_PASSWORD"
  role="${svc}_svc"
  psql -d "${DB_NAME}" -v ON_ERROR_STOP=1 -v role="${role}" -v pw="${!pw_var}" -v db="${DB_NAME}" <<'SQL'
SELECT format('CREATE ROLE %I LOGIN PASSWORD %L', :'role', :'pw')
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = :'role') \gexec
SELECT format('ALTER ROLE %I WITH LOGIN PASSWORD %L', :'role', :'pw') \gexec
SELECT format('CREATE SCHEMA IF NOT EXISTS %I AUTHORIZATION %I', :'role', :'role') \gexec
SELECT format('ALTER ROLE %I SET search_path = %I', :'role', :'role') \gexec
SELECT format('GRANT CONNECT ON DATABASE %I TO %I', :'db', :'role') \gexec
SQL
  echo "OK: role/schema ${role}"
done

# Role chỉ đọc số liệu hệ thống cho postgres-exporter (Prometheus).
psql -d "${DB_NAME}" -v ON_ERROR_STOP=1 -v pw="${MONITOR_DB_PASSWORD}" -v db="${DB_NAME}" <<'SQL'
SELECT format('CREATE ROLE hospital_monitor LOGIN PASSWORD %L', :'pw')
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'hospital_monitor') \gexec
SELECT format('ALTER ROLE hospital_monitor WITH LOGIN PASSWORD %L', :'pw') \gexec
GRANT pg_monitor TO hospital_monitor;
SELECT format('GRANT CONNECT ON DATABASE %I TO hospital_monitor', :'db') \gexec
SQL

# Không cho role bất kỳ tạo object trong schema public.
psql -d "${DB_NAME}" -v ON_ERROR_STOP=1 -c "REVOKE CREATE ON SCHEMA public FROM PUBLIC"
echo "Hoàn tất khởi tạo database ${DB_NAME}."
