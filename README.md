# Hệ thống quản lý lịch khám và quy trình khám bệnh (mô phỏng)

Đồ án DevOps theo kiến trúc Microservices: Java 21, Spring Boot 3.4, Gradle (Groovy DSL), PostgreSQL (VPS riêng),
RabbitMQ, Spring Cloud Gateway, Docker/Compose, GitHub Actions + GHCR, Prometheus/Grafana, Fluent Bit/Elasticsearch/Kibana.
**Chỉ dùng dữ liệu giả lập, không có hồ sơ sức khỏe thật.**

> Trạng thái kiểm chứng: mã Java **chưa được biên dịch/test toàn bộ cùng Spring**; Gradle Wrapper không tải được distribution do môi trường hiện tại không phân giải DNS `services.gradle.org`.
> Xem mục [9](#9-kiểm-chứng-và-giới-hạn-còn-lại) để biết phần nào đã chạy thật.

> VPS 2 vCPU / 6 GB RAM / 40 GB: dùng profile giới hạn tài nguyên tại
> [`deploy/VPS_2VCPU_6GB.md`](deploy/VPS_2VCPU_6GB.md) trước khi triển khai.

## 1. Kiến trúc

```mermaid
flowchart LR
  C[Client / Postman] -->|HTTPS :443| PX[Nginx TLS reverse proxy]
  PX -->|HTTP loopback :8080| GW[api-gateway]
  GW --> P[patient-service]
  GW --> D[doctor-service]
  GW --> A[appointment-service]
  GW --> E[examination-service]
  GW --> B[billing-service]
  GW --> N[notification-service]
  A -- REST + timeout/retry --> P
  A -- REST + timeout/retry --> D
  E -- REST + timeout/retry --> A
  A -- outbox --> MQ{{RabbitMQ<br/>hospital.events}}
  E -- outbox --> MQ
  B -- outbox --> MQ
  MQ -- examination.completed --> A
  MQ -- examination.completed --> B
  MQ -- appointment.* / examination.* / invoice.* --> N
  P & D & A & E & B & N --> PG[(PostgreSQL VPS<br/>1 schema + 1 role / service)]
```

| Service | Cổng app / quản trị | Schema | Trách nhiệm |
|---|---|---|---|
| api-gateway | 127.0.0.1:8080 / 9080 | – | Định tuyến, X-Api-Key, xác thực token, ký danh tính nội bộ, Correlation ID, retry GET, timeout |
| patient-service | 8081 / 9081 | `patient_svc` | Hồ sơ hành chính bệnh nhân |
| doctor-service | 8082 / 9082 | `doctor_svc` | Bác sĩ, chuyên khoa, lịch làm việc, sinh khung giờ |
| appointment-service | 8083 / 9083 | `appointment_svc` | Đặt/đổi/hủy/xác nhận lịch, chống trùng, giờ trống |
| examination-service | 8084 / 9084 | `examination_svc` | Ghi nhận kết quả khám mô phỏng |
| billing-service | 8085 / 9085 | `billing_svc` | Hóa đơn, thanh toán mô phỏng |
| notification-service | 8086 / 9086 | `notification_svc` | Thông báo (mô phỏng), nhận webhook cảnh báo |
| common-observability | – | – | Thư viện dùng chung: Correlation ID, JSON log, lỗi chuẩn, idempotency, outbox, retry, topology RabbitMQ |

Cổng quản trị (`9080–9086`) phục vụ `/actuator/health` và `/actuator/prometheus`, **không publish ra host**; chỉ Prometheus
và healthcheck trong mạng Docker truy cập được. Production chỉ mở Nginx `80/443`; gateway bind loopback `127.0.0.1:8080`.

### Luồng nghiệp vụ
1. Tìm bác sĩ/giờ trống: `GET /api/doctors`, `GET /api/appointments/available-slots` (= giờ làm việc − lịch đã đặt − giờ đã qua).
2. Đặt lịch `POST /api/appointments` (bắt buộc `Idempotency-Key`): xác thực bệnh nhân/bác sĩ/khung giờ qua REST, kiểm tra xung đột, ghi DB + outbox.
3. Khám xong `POST /api/examinations` → sự kiện `examination.completed`.
4. billing tạo hóa đơn tự động; appointment chuyển `COMPLETED`; notification gửi thông báo cho mọi thay đổi.

### Quyết định kỹ thuật chính
- **Chống chồng lấn `[slot_start, slot_end)`**: (1) advisory lock theo bác sĩ rồi bệnh nhân trong transaction;
  (2) truy vấn giao nhau; (3) `EXCLUDE USING gist` với `tstzrange` cho trạng thái `BOOKED`/`CONFIRMED`.
  08:00–09:00 chặn 08:30–09:00; 09:00–10:00 được phép. Ca làm việc bác sĩ được kiểm tra dưới khóa dòng bác sĩ.
- **Idempotency**: khóa đi qua `IN_PROGRESS` → `COMPLETED`/`FAILED`. Ghi nghiệp vụ và đánh dấu `COMPLETED` commit cùng
  một transaction, nên crash không nhân đôi. Cùng key + cùng nội dung → trả lại kết quả cũ; khác nội dung → 422;
  đang xử lý → 409; `FAILED` được thử lại. Hóa đơn tự động còn có unique `examination_id`.
- **Transactional Outbox**: `published_at` chỉ được ghi khi broker ack **và** message không bị trả về (mandatory).
  At-least-once, `SKIP LOCKED`; consumer phải idempotent.
- **Timeout/retry có giới hạn**: REST nội bộ connect 2s / read 3s, tối đa 3 lần, backoff mũ + jitter, chỉ retry lỗi I/O, 502/503/504, 429; gateway chỉ retry GET (tối đa 2 lần). Consumer RabbitMQ retry 3 lần rồi vào DLQ `<queue>.dlq`.
- **Bảo mật dữ liệu**: fail-closed `X-Api-Key` + token người dùng + RBAC/ownership (bảng dưới); sự kiện không chứa chẩn đoán;
  log chỉ chứa ID; mỗi service một role DB chỉ có quyền trên schema của mình.

### Xác thực và phân quyền
1. Client gửi `X-Api-Key` và `Authorization: Bearer <token>`. Token mô phỏng ký HMAC (không phải JWT), sống tối đa 24h:
   `GATEWAY_USER_TOKEN_SECRET=... ./deploy/issue-token.sh PATIENT <patientId>`.
2. Gateway xác minh token, ghi đè các header `X-User-*`/`X-Auth-*` do client gửi và ký phiên bản v2 bằng
   `INTERNAL_AUTH_SECRET`: HTTP method + canonical raw path + canonical raw query + SHA-256 digest của raw body
   + user/role + timestamp + nonce ngẫu nhiên 256-bit. Service xác minh HMAC-SHA256, chỉ chấp nhận timestamp
   trong cửa sổ ±60 giây và claim nonce một lần; cache nonce TTL đến hết cửa sổ hợp lệ. Request body ký tối đa 1 MiB.
   Nonce store hiện ở bộ nhớ từng JVM; cache mất khi tiến trình restart và không chia sẻ giữa các replica. Với
   triển khai production nhiều replica hoặc yêu cầu anti-replay bền qua restart, thay bằng shared store
   (ví dụ Redis `SET NX` + TTL) để chống replay xuyên replica.

| Tài nguyên | PATIENT | DOCTOR | STAFF / ADMIN |
|---|---|---|---|
| patients | chỉ hồ sơ của mình (đọc/sửa) | không | toàn bộ |
| doctors, ca làm việc | đọc | đọc | đọc/ghi |
| appointments | của mình (đặt, đổi, hủy) | lịch của mình (xác nhận, đổi, hủy) | toàn bộ |
| examinations | đọc của mình | ghi/đọc ca do mình khám | toàn bộ |
| invoices | đọc và thanh toán của mình | không | toàn bộ |
| notifications | của mình | không | toàn bộ |

`userId` của PATIENT/DOCTOR phải bằng ID bản ghi bệnh nhân/bác sĩ.

## 2. Chạy local

Yêu cầu: JDK 21, Docker.

### Quy ước file môi trường

Repository cố ý **không có `.env.example`** vì cấu hình local và VPS dùng database endpoint khác nhau:

- `.env.local.example`: mẫu chạy local cùng `docker-compose.local-db.yml` (`DB_HOST=postgres`).
- `.env.vps.example`: mẫu production kết nối PostgreSQL trên VPS-DB riêng; gateway mặc định bind `127.0.0.1` để chỉ Nginx/Caddy trên cùng VPS truy cập được.
- Khi chạy, sao chép đúng một mẫu thành file runtime `.env`, thay toàn bộ `CHANGE_ME` và đặt quyền `chmod 600 .env`. Không commit `.env` hoặc bất kỳ `.env.*` runtime nào.
- `.gitignore` bỏ qua mọi `.env*` rồi chỉ allowlist lại hai template đã làm sạch. `.dockerignore` tiếp tục loại cả runtime env lẫn template khỏi Docker build context; Compose nạp `.env` từ host, không bake cấu hình vào image.

Không dùng `.env.local.example` trên VPS production và không dùng `docker-compose.local-db.yml` trên VPS-DB riêng.

```bash
./gradlew build                  # biên dịch + unit test + Checkstyle + JaCoCo
./gradlew integrationTest        # Testcontainers (PostgreSQL + RabbitMQ thật), cần Docker
```

Chạy toàn bộ stack kèm PostgreSQL cục bộ:

```bash
cp .env.local.example .env       # thay mọi CHANGE_ME (mỗi secret ký: openssl rand -hex 32)
docker compose -f docker-compose.yml -f docker-compose.local-db.yml build
docker compose -f docker-compose.yml -f docker-compose.local-db.yml --env-file .env up -d --wait
set -a; . ./.env; set +a; ./deploy/smoke-test.sh      # kiểm tra end-to-end
```

Chạy một service bằng Gradle (profile `local` cho log dễ đọc): cần PostgreSQL + RabbitMQ chạy sẵn, rồi
`INTERNAL_AUTH_SECRET=... SPRING_DATASOURCE_PASSWORD=... SPRING_PROFILES_ACTIVE=local ./gradlew :patient-service:bootRun`.

## 3. Triển khai production (VPS)

Hai máy: **VPS-DB** (PostgreSQL) và **VPS-APP** (Docker). Mỗi service có database role riêng.

**VPS-DB** (một lần):
1. Cài PostgreSQL 16, bật SSL, `listen_addresses`, và `pg_hba.conf` chỉ cho IP của VPS-APP: `hostssl hospital all <ip-vps-app>/32 scram-sha-256`; firewall chỉ mở 5432 cho VPS-APP.
2. Chạy `deploy/postgres/init-schemas.sh` (xem hướng dẫn trong đầu file) để tạo database `hospital`, extension `btree_gist`, 6 role/schema và role `hospital_monitor`. Flyway của từng service tự tạo bảng khi khởi động.

**VPS-APP** (một lần): cài Docker Engine + Compose v2, Nginx, `rsync`, `curl`, `jq`; `sudo sysctl -w vm.max_map_count=262144` (Elasticsearch, ghi vào `/etc/sysctl.d`);
tạo user `deploy` thuộc nhóm `docker`; `mkdir -p /opt/hospital`; tạo `/opt/hospital/.env` từ `.env.vps.example` (`chmod 600`) với secret thật. Mẫu đặt `GATEWAY_BIND_ADDR=127.0.0.1`; không đổi thành `0.0.0.0` trên VPS production.

### HTTPS edge bằng Nginx

`deploy/proxy/nginx/hospital.conf.example` là cấu hình reverse proxy mẫu chạy trực tiếp trên VPS-APP (không thêm container và không đổi kiến trúc microservices):

1. Trỏ DNS `hospital.example.com` về VPS-APP, cài Nginx + Certbot, tạo `/var/www/certbot`; thay domain trong `deploy/proxy/nginx/acme-bootstrap.conf.example`, enable tạm site HTTP này rồi `nginx -t` và reload.
2. Cấp certificate bằng webroot: `sudo certbot certonly --webroot -w /var/www/certbot -d hospital.example.com`.
3. Thay domain trong `deploy/proxy/nginx/hospital.conf.example`, copy vào `/etc/nginx/sites-available/hospital`, enable site, tắt bootstrap site, chạy `sudo nginx -t && sudo systemctl reload nginx`. Cấu hình HTTP-01 challenge vẫn được giữ để Certbot renew.
4. Firewall chỉ mở TCP `80/443` từ Internet. Không mở `8080`; Nginx terminate TLS rồi proxy HTTP qua `127.0.0.1:8080`. Các cổng service và management vẫn nằm trong Docker network.
5. Sau khi cập nhật `.env` có bind loopback, chạy lại Compose. Kiểm tra `curl -I https://<domain>` và chạy smoke test qua proxy:
   `GATEWAY_API_KEY=... GATEWAY_USER_TOKEN_SECRET=... ./deploy/smoke-test.sh --tls https://<domain>`.

Smoke test qua HTTP chỉ dành cho loopback/local hoặc bước deploy nội bộ trên VPS: `./deploy/smoke-test.sh --local-http`. Script mặc định xác minh TLS certificate của URL HTTPS; không dùng `curl -k` để bỏ qua kiểm tra chứng chỉ.

**GitHub** — tạo Environment `production` (bật Required reviewers nếu muốn duyệt thủ công) và các secret:

| Secret | Ý nghĩa |
|---|---|
| `VPS_HOST`, `VPS_USER`, `VPS_PORT` (tuỳ chọn) | Địa chỉ SSH của VPS-APP |
| `VPS_SSH_KEY` | Private key riêng cho CI (quyền chỉ trên user `deploy`) |
| `VPS_KNOWN_HOSTS` | Kết quả `ssh-keyscan -p <port> <host>` — ghim host key |
| `GHCR_PULL_USER`, `GHCR_PULL_TOKEN` (tuỳ chọn) | PAT `read:packages` để VPS pull image lâu dài (mặc định dùng `GITHUB_TOKEN` của job) |

**Nâng cấp từ bản trước** (làm theo thứ tự, trước khi merge):
1. Chạy lại `deploy/postgres/init-schemas.sh` để tạo `btree_gist`; thiếu bước này appointment-service không khởi động được.
2. Tìm dữ liệu đang chồng lấn (nếu có kết quả, hủy bớt lịch trước, nếu không migration V2 sẽ lỗi):
   ```sql
   SELECT a.id, b.id FROM appointment_svc.appointments a JOIN appointment_svc.appointments b
     ON a.id < b.id AND (a.doctor_id = b.doctor_id OR a.patient_id = b.patient_id)
    AND a.slot_start < b.slot_end AND b.slot_start < a.slot_end
   WHERE a.status IN ('BOOKED','CONFIRMED') AND b.status IN ('BOOKED','CONFIRMED');
   ```
3. Thêm `GATEWAY_USER_TOKEN_SECRET`, `INTERNAL_AUTH_SECRET`, `ALERT_WEBHOOK_SECRET` vào `.env`; client bắt đầu gửi Bearer token.

Đặt `IMAGE_NAMESPACE` trong `.env` là chủ sở hữu GitHub viết thường (CI cũng truyền biến này khi deploy).

### Pipeline
- **CI** (`ci.yml`, mọi PR + push `main`/`develop`): Gradle build + unit test + Checkstyle + cổng JaCoCo (≥60% dòng, phạm vi ở `build.gradle`) → integration test → với từng service: build Docker + **Trivy** (chặn HIGH/CRITICAL có bản vá) → lưu báo cáo test/Trivy làm artifact.
- **CD** (`cd.yml`, tự chạy sau khi CI trên `main` xanh): tag = **full commit SHA**, tag đã tồn tại thì không push đè, digest ghi vào job summary → build → Trivy → SBOM → `docker push` lên `ghcr.io/<owner>/hospital-<service>:<sha>` → rsync file triển khai → SSH chạy `deploy/deploy.sh deploy <tag>`.
- `deploy.sh`: pull → `up --wait` (healthcheck từng container) → **smoke test nghiệp vụ end-to-end** qua HTTP loopback (`deploy/smoke-test.sh --local-http`) → ghi `.deployed_tag`/`.previous_tag`. Smoke test lỗi ⇒ in log, **tự rollback** về tag trước, chạy lại smoke test, workflow báo đỏ. Có thể chạy thêm cùng script qua HTTPS edge với `--tls https://<domain>`.
- **Tag trên GHCR không bất biến**: GHCR không có tùy chọn tag immutability. Ai có `packages: write` vẫn ghi đè được,
  nên hạn chế quyền ghi package (Package settings → Manage access) và đối chiếu digest khi cần.
- **Actions ghim theo commit SHA** (Dependabot cập nhật). `trivy-action` cũ `0.28.0` nằm trong dải bị chiếm quyền
  (CVE-2026-33634); nay dùng v0.35.0. Nếu workflow cũ từng chạy trong 19–20/03/2026, hãy xoay mọi secret.
- **Rollback thủ công**: workflow `Rollback` (nhập tag hoặc để trống = bản trước) hoặc `./deploy/deploy.sh rollback [tag]`. Xem trạng thái: `./deploy/deploy.sh status`.

## 4. Giám sát và log

```bash
docker compose -f docker-compose.yml -f docker-compose.observability.yml --env-file .env up -d
```
cAdvisor (privileged) mặc định tắt; bật bằng `COMPOSE_PROFILES=cadvisor`. Elasticsearch nằm trên mạng internal riêng.

Các UI chỉ bind `127.0.0.1`; truy cập qua SSH tunnel:
`ssh -L 3000:localhost:3000 -L 5601:localhost:5601 -L 9090:localhost:9090 deploy@<vps-app>`.

| Công cụ | URL | Ghi chú |
|---|---|---|
| Grafana | http://localhost:3000 | Dashboard *Overview*, *Service detail* (chọn service), *Infrastructure* — tự provision |
| Prometheus | http://localhost:9090 | Scrape 7 service, RabbitMQ, Postgres, node, cAdvisor, Fluent Bit; luật cảnh báo trong `observability/prometheus/rules/alerts.yml` |
| Alertmanager | http://localhost:9093 | Webhook → notification-service (ghi log cảnh báo, xem được trên Kibana) |
| Kibana | http://localhost:5601 | Data view `hospital-logs-*` tạo sẵn; log giữ 7 ngày (ILM) |

Cảnh báo: `ServiceDown`, `RabbitMQDown`, `HighErrorRate` (>5% 5xx), `HighLatencyP95`, `DeadLetterQueueNotEmpty`, `OutboxPublishFailing`, `JvmHeapUsageHigh`, `HostMemoryLow`, `HostDiskAlmostFull`.

**Log chuẩn hóa** (mỗi dòng một JSON): `timestamp`, `service`, `level`, `correlationId`, `message`, `logger`, `thread`.
Fluent Bit đọc log Docker → Elasticsearch (`hospital-logs-YYYY.MM.DD`). Trên Kibana → Discover:
`correlationId : "demo-001"`, `service : "billing-service" and level : "ERROR"`.

## 5. Kịch bản demo (theo đề cương)

Đặt `export API=https://<domain> KEY=<GATEWAY_API_KEY>` (đi qua Nginx TLS) và
`export TOKEN=$(GATEWAY_USER_TOKEN_SECRET=... ./deploy/issue-token.sh ADMIN)`. Nếu chạy curl trực tiếp trên VPS,
đặt `API=http://127.0.0.1:8080` để dùng HTTP loopback.

1. **CI chặn lỗi**: tạo nhánh, cố ý sửa một assert trong test → mở PR → job *Build & test* đỏ, không merge được. Sửa lại → xanh.
2. **Merge → image → deploy**: merge PR; tab Actions cho thấy CD: build, Trivy, push GHCR (tag = full commit SHA), deploy, smoke test. Kiểm tra `./deploy/deploy.sh status` trên VPS.
3. **Request nghiệp vụ → Grafana**: chạy `deploy/smoke-test.sh --tls https://<domain>` (hoặc `--local-http` từ VPS) hay các lệnh dưới; xem panel *Request rate*, *Lịch hẹn tạo mới*, *Xung đột đặt trùng*.
4. **Truy vết bằng Correlation ID**:
   ```bash
   curl -H "X-Api-Key: $KEY" -H "Authorization: Bearer $TOKEN" -H "X-Correlation-Id: demo-001" -H "Idempotency-Key: k1" -H 'Content-Type: application/json' \
     -d '{"patientId":"aaaaaaaa-0000-4000-8000-000000000001","doctorId":"bbbbbbbb-0000-4000-8000-000000000001","slotStart":"<start từ available-slots>"}' $API/api/appointments
   ```
   Kibana: `correlationId : "demo-001"` → thấy log của gateway, appointment-service, patient/doctor-service, outbox, notification-service.
5. **Service ngừng hoạt động**: `docker stop hospital-doctor-service` → sau ~1 phút `ServiceDown` firing (Prometheus/Alertmanager; log `alert_received` trên Kibana); đặt lịch trả `503 DOWNSTREAM_UNAVAILABLE` sau retry có giới hạn; phân tích trên dashboard *Service detail*; khôi phục `docker start hospital-doctor-service`.
   Mô phỏng tăng lỗi: đặt `APP_FAULT_ENABLED=true APP_FAULT_ERROR_RATE=0.5` trong `.env` rồi `docker compose up -d` → cảnh báo `HighErrorRate`.
6. **Release lỗi có kiểm soát + rollback**: Actions → *CD* → *Run workflow* → bật `simulate_faulty_release`. Release mới trả 500 ở API nghiệp vụ, smoke test đỏ, `deploy.sh` tự rollback về tag trước (xem `releases.log`: `FAILED` rồi `ROLLED_BACK`).

Idempotency & chống trùng nhanh bằng curl: gửi lại cùng `Idempotency-Key` → cùng lịch (`Idempotent-Replayed: true`); bệnh nhân khác, cùng giờ → `409 SLOT_ALREADY_BOOKED`.

## 6. API (qua gateway, header `X-Api-Key` + `Authorization: Bearer`; tùy chọn `X-Correlation-Id`)

Lỗi trả dạng `{timestamp,status,code,message,path,correlationId,details[]}`.

| Method & path | Mô tả |
|---|---|
| `POST /api/patients`, `GET /api/patients/{id}`, `GET /api/patients?keyword=&page=&size=`, `PUT /api/patients/{id}` | Bệnh nhân (409 `PATIENT_PHONE_EXISTS`) |
| `POST /api/doctors`, `GET /api/doctors?specialty=`, `GET /api/doctors/{id}` | Bác sĩ |
| `POST/GET /api/doctors/{id}/schedules` | Ca làm việc hằng tuần (`dayOfWeek` 1=Thứ Hai…7; 409 `SCHEDULE_OVERLAP`) |
| `GET /api/doctors/{id}/working-slots?date=YYYY-MM-DD` | Khung giờ làm việc (dùng nội bộ bởi appointment) |
| `GET /api/appointments/available-slots?doctorId=&date=` | Giờ trống |
| `POST /api/appointments` **+ `Idempotency-Key`** | Đặt lịch `{patientId,doctorId,slotStart,reason}` → 201 / 409 `SLOT_ALREADY_BOOKED`, `PATIENT_SLOT_CONFLICT` / 422 `SLOT_NOT_AVAILABLE`, `SLOT_IN_PAST`, `PATIENT_NOT_FOUND`, `DOCTOR_NOT_FOUND` |
| `GET /api/appointments/{id}`, `GET /api/appointments?patientId=&doctorId=&status=` | Tra cứu |
| `PUT /api/appointments/{id}/reschedule` `{newSlotStart}` | Đổi lịch (phát `appointment.rescheduled`) |
| `POST /api/appointments/{id}/confirm`, `POST /api/appointments/{id}/cancel` `{reason}` | Xác nhận / hủy (idempotent) |
| `POST /api/examinations` `{appointmentId,symptoms,diagnosis,prescription,serviceFee?}` | Ghi nhận khám (409 `EXAMINATION_ALREADY_RECORDED`, `APPOINTMENT_NOT_EXAMINABLE`) |
| `GET /api/examinations/{id}`, `GET /api/examinations?patientId=` | Kết quả khám |
| `POST /api/invoices` **+ `Idempotency-Key`**, `GET /api/invoices/{id}`, `GET /api/invoices?patientId=&examinationId=&status=` | Hóa đơn (tự tạo khi khám xong; POST dùng cho hóa đơn thủ công) |
| `POST /api/invoices/{id}/pay` `{method: CASH\|CARD\|TRANSFER}` | Thanh toán mô phỏng |
| `GET /api/notifications?patientId=` | Thông báo của bệnh nhân |

Sự kiện (exchange `hospital.events`, topic): `appointment.created|rescheduled|confirmed|cancelled`, `examination.completed`, `invoice.created|paid`.
Queue: `appointment-service.examination-completed`, `billing-service.examination-completed`, `notification-service.events` — mỗi queue có DLQ `<queue>.dlq`.

Dữ liệu demo có sẵn: bệnh nhân `aaaaaaaa-0000-4000-8000-00000000000{1,2,3}`, bác sĩ `bbbbbbbb-0000-4000-8000-00000000000{1,2,3}` (làm việc Thứ Hai–Thứ Sáu, 08:00–11:30 và 13:30–17:00, khung 30 phút).

## 7. Xử lý sự cố thường gặp

| Hiện tượng | Kiểm tra |
|---|---|
| Container `unhealthy`/restart | `docker compose logs <service>`; sai mật khẩu DB, DB không cho IP của VPS-APP (`pg_hba.conf`), thiếu `sslmode` |
| `503 DOWNSTREAM_UNAVAILABLE` | Service được gọi đang down; xem dashboard *Service detail* và `docker ps` |
| Hóa đơn/thông báo không xuất hiện | RabbitMQ down hoặc DLQ có message (`DeadLetterQueueNotEmpty`); outbox lưu sự kiện trong DB và tự phát lại — xem `outbox_events.last_error` |
| Elasticsearch không lên | `vm.max_map_count`, thiếu RAM (cần ~1 GB) |
| Smoke test đỏ sau deploy | Xem `releases.log`, log in ra trong job; hệ thống đã tự rollback — dùng workflow *Rollback* nếu cần quay về tag khác |
| `401 UNAUTHORIZED` | Thiếu/sai `X-Api-Key` hoặc token hết hạn; lệch giờ giữa container |
| `403 ACCESS_DENIED` | Vai trò/chủ sở hữu không khớp (bảng phân quyền) |
| `503 GATEWAY_MISCONFIGURED` | `GATEWAY_API_KEY` rỗng hoặc còn placeholder |
| `outbox_events.last_error` chứa `NO_ROUTE` | Chưa có queue bind routing key; kiểm tra consumer đã khởi động |

## 8. Cấu trúc thư mục

```
common-observability/ api-gateway/ patient-service/ doctor-service/ appointment-service/
examination-service/ billing-service/ notification-service/     # mỗi module có Dockerfile (trừ common) + Flyway + test
docker-compose.yml  docker-compose.observability.yml  docker-compose.local-db.yml  .env.local.example  .env.vps.example
deploy/        deploy.sh  smoke-test.sh  postgres/init-schemas.sh  rabbitmq/  proxy/nginx/ (TLS + ACME bootstrap)
observability/ prometheus/ alertmanager/ grafana/ fluent-bit/ elasticsearch/ kibana/
.github/workflows/ ci.yml cd.yml rollback.yml     config/checkstyle/
```

## 9. Kiểm chứng và giới hạn còn lại

**Kiểm tra trong lần cập nhật này:** biên dịch bằng `javac` phần lõi JDK của `InternalAuth` và chạy sanity check ký/xác minh/replay;
`bash -n` và kiểm tra nhánh từ chối HTTP không-loopback của smoke test; `nginx -t` cho cả cấu hình TLS và ACME bootstrap.
**Chưa thể chạy:** Gradle build/test/Checkstyle/JaCoCo vì Gradle Wrapper không tải được Gradle 8.14.3 (`services.gradle.org` không phân giải DNS trong môi trường này).
Docker Compose runtime, full Spring compilation, JUnit unit/integration tests, image build và smoke test end-to-end cũng chưa được chạy trong lần cập nhật này.
Thứ tự đề xuất: `./gradlew build` → `./gradlew integrationTest` → `docker compose ... up --wait` → `deploy/smoke-test.sh`.

**Giới hạn còn lại:**
- Gateway chỉ nói HTTP bên trong loopback/Docker network; cấu hình Nginx TLS edge mẫu nằm ở `deploy/proxy/nginx/`. Không publish gateway trực tiếp ra Internet; trên VPS giữ `GATEWAY_BIND_ADDR=127.0.0.1` và chỉ mở 80/443 tại reverse proxy.
- Token mô phỏng: không có đăng nhập, không thu hồi được trước hạn; ai giữ secret cấp được mọi vai trò.
- Một `INTERNAL_AUTH_SECRET` dùng chung: service bị chiếm có thể giả mọi danh tính. Chữ ký v2 bao gồm method,
  canonical path/query, SHA-256 body, timestamp và nonce; replay bị chặn trong TTL nonce tại từng JVM. Chưa có mTLS.
  Nonce cache hiện chưa chia sẻ giữa nhiều replica; production scale-out cần Redis/shared store. Chưa có rate limit.
- Publisher return chỉ phát hiện khi **không queue nào** nhận. Nếu một trong nhiều queue cùng routing key chưa được khai báo
  (vd. billing chưa từng khởi động) thì sự kiện vẫn được coi là đã phát.
- Elasticsearch/Kibana tắt xpack security; fluent-bit chạy root; cAdvisor (nếu bật) privileged.
- Image nền và image bên thứ ba ghim theo version tag, chưa ghim digest.
- Ngưỡng coverage chỉ áp cho các lớp liệt kê trong `build.gradle`, không phải toàn dự án.
