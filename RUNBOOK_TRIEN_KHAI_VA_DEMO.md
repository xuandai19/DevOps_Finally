# RUNBOOK CHẠY, BUILD, CI/CD, TRIỂN KHAI VPS VÀ KIỂM THỬ

**Dự án:** Hospital Management – Hệ thống quản lý lịch khám và quy trình khám bệnh (mô phỏng)  
**Phiên bản hướng dẫn:** 24/12/2026  
**Đối tượng:** Thành viên phát triển, người vận hành VPS và người trình bày/bảo vệ đồ án DevOps.

> **Phạm vi an toàn:** Chỉ sử dụng dữ liệu giả lập. Không nhập hồ sơ bệnh nhân, triệu chứng, chẩn đoán, đơn thuốc hoặc thông tin nhận dạng của người thật. Mọi lệnh phá hủy dữ liệu phải được giới hạn trong môi trường local.
>
> **Quy ước lệnh:** Các ví dụ dùng Bash trên Linux/macOS hoặc WSL2. Trên Windows nên chạy trong WSL2/Ubuntu để có `bash`, `date -d`, `openssl`, `curl` và Docker Compose tương thích.

---

## 0. Bản đồ triển khai và tiêu chí hoàn thành

### 0.1. Kiến trúc triển khai

- 6 microservices: `patient-service`, `doctor-service`, `appointment-service`, `examination-service`, `billing-service`, `notification-service`.
- `api-gateway` là điểm vào duy nhất của client; trên VPS bind `127.0.0.1:8080`.
- `common-observability` là thư viện Java dùng chung, không phải container/service chạy độc lập.
- RabbitMQ phục vụ sự kiện bất đồng bộ; PostgreSQL trên VPS-DB là database dùng chung về mặt máy chủ nhưng mỗi service có schema và role riêng.
- Nginx chạy trên VPS-APP terminate HTTPS ở cổng 443, sau đó proxy nội bộ tới gateway qua HTTP loopback `127.0.0.1:8080`.
- Prometheus, Alertmanager, Grafana, Fluent Bit, Elasticsearch và Kibana chạy trong stack observability.

### 0.2. Những minh chứng cần có khi bảo vệ

| Nhóm BA | Minh chứng nên lưu |
|---|---|
| Microservices và nghiệp vụ | Sơ đồ kiến trúc; danh sách 6 service; ảnh/curl luồng đặt lịch → khám → hóa đơn → thông báo |
| Ranh giới dữ liệu | `init-schemas.sh`, danh sách schema/role, Flyway migration của từng service |
| CI | Pull Request; job build/test; Checkstyle; JaCoCo; integration test; artifact báo cáo |
| Security scan | Trivy report của từng image; SBOM trên GitHub Actions |
| CD | Commit SHA; GHCR image/tag/digest; log deploy; `deploy.sh status` |
| Smoke test | Kết quả `SMOKE OK` qua TLS và/hoặc loopback |
| Monitoring | Prometheus targets/rules; Grafana Overview, Service detail, Infrastructure; alert firing/resolved |
| Centralized logging | Kibana Discover tìm bằng `correlationId` của smoke test |
| Resilience/rollback | Service-down test; log/metrics; release lỗi có kiểm soát; log rollback thành công |

**Không đánh dấu một mục là đã hoàn thành chỉ vì có file cấu hình.** Chỉ ghi nhận “đã kiểm chứng” sau khi chạy lệnh/kịch bản và lưu ảnh chụp, log hoặc artifact tương ứng.

---

## 1. Chuẩn bị môi trường phát triển local

### 1.1. Công cụ cần cài

| Công cụ | Yêu cầu/sử dụng |
|---|---|
| JDK | Java 21 |
| Gradle | Dùng Gradle Wrapper trong repo; wrapper tải Gradle 8.14.3 nếu máy chưa có |
| Docker Engine/Desktop | Bật Docker daemon |
| Docker Compose | Plugin Compose v2 (`docker compose`, không phải lệnh `docker-compose` đời cũ) |
| Git | Quản lý source và push GitHub |
| `curl`, `jq`, `openssl` | Smoke test, kiểm tra JSON và sinh secret |
| `psql` | Chỉ cần khi khởi tạo PostgreSQL VPS hoặc kiểm tra DB |

Kiểm tra phiên bản:

```bash
java -version
docker version
docker compose version
git --version
curl --version
jq --version
openssl version
```

Kết quả Java phải là phiên bản 21. Docker daemon phải hoạt động trước khi chạy Docker Compose hoặc Testcontainers.

### 1.2. Giải nén và vào thư mục dự án

```bash
unzip hospital-management-security-tls-fixed.zip
cd hospital-management
```

Nếu đã clone repository:

```bash
cd hospital-management
```

Kiểm tra các module chính:

```bash
ls common-observability api-gateway patient-service doctor-service \
  appointment-service examination-service billing-service notification-service
```

### 1.3. Quy ước file môi trường

Repository cố ý không dùng `.env.example` chung vì local và VPS có database endpoint khác nhau:

- `.env.local.example`: dùng với `docker-compose.local-db.yml`; `DB_HOST=postgres` trỏ tới PostgreSQL container local.
- `.env.vps.example`: dùng trên VPS-APP; `DB_HOST` trỏ tới PostgreSQL ở VPS-DB riêng; `DB_SSLMODE=require`.
- Khi chạy, sao chép đúng một template thành `.env`, điền giá trị thật và đặt quyền `600`.
- Không commit `.env`, không gửi `.env` qua chat và không đưa secret vào README, issue, ảnh demo hoặc log.
- `.gitignore` bỏ qua env runtime và chỉ allowlist hai template; `.dockerignore` loại env khỏi Docker build context.

Chạy local:

```bash
cp .env.local.example .env
chmod 600 .env
```

Mở `.env` bằng editor và thay **tất cả** `CHANGE_ME`. Sinh secret ngẫu nhiên, mỗi biến dùng một giá trị khác nhau:

```bash
# API key – tối thiểu ví dụ 24 bytes
openssl rand -hex 24

# Chạy riêng từng lần để sinh các secret khác nhau (mỗi secret >= 32 bytes)
openssl rand -hex 32
openssl rand -hex 32
openssl rand -hex 32
```

Các secret cần điền riêng:

- `GATEWAY_API_KEY`
- `GATEWAY_USER_TOKEN_SECRET`
- `INTERNAL_AUTH_SECRET`
- `ALERT_WEBHOOK_SECRET`
- `RABBITMQ_PASSWORD`
- `POSTGRES_PASSWORD`
- `PATIENT_DB_PASSWORD`, `DOCTOR_DB_PASSWORD`, `APPOINTMENT_DB_PASSWORD`
- `EXAMINATION_DB_PASSWORD`, `BILLING_DB_PASSWORD`, `NOTIFICATION_DB_PASSWORD`
- `MONITOR_DB_PASSWORD`
- `GRAFANA_ADMIN_PASSWORD`

Đối với local, giữ `DB_HOST=postgres`, `DB_SSLMODE=disable`, `GATEWAY_BIND_ADDR=127.0.0.1` và `DEPLOY_ENV=local`.

Nạp biến vào terminal hiện tại để chạy smoke test hoặc token helper:

```bash
set -a
. ./.env
set +a
```

Kiểm tra `.env` không bị Git theo dõi:

```bash
git check-ignore -v .env
```

Kết quả cần chỉ ra rule ignore. Không dùng `cat .env` hoặc chụp màn hình toàn bộ file khi gửi minh chứng.

---

## 2. Build, unit test, integration test và quality gate

Thực hiện tại thư mục gốc dự án.

### 2.1. Kiểm tra Gradle Wrapper

```bash
./gradlew --version
```

Lần chạy đầu cần kết nối Internet để tải Gradle 8.14.3. Nếu lỗi DNS/proxy khi tải distribution, cần sửa kết nối mạng/proxy của máy trước; không thay đổi version wrapper chỉ để né lỗi mạng.

### 2.2. Build toàn bộ monorepo

```bash
./gradlew clean build --stacktrace
```

Lệnh này là bước chính để biên dịch các module, chạy unit test, Checkstyle và các task `check` gắn trong build.

### 2.3. Chạy integration test

```bash
./gradlew integrationTest --stacktrace
```

Integration test dùng Testcontainers, cần Docker daemon và quyền truy cập Docker socket. Test tạo PostgreSQL/RabbitMQ container độc lập; không thay thế smoke test sáu service đang chạy.

### 2.4. Kiểm tra coverage và Checkstyle tường minh

```bash
./gradlew jacocoTestCoverageVerification
./gradlew checkstyleMain checkstyleTest
```

Checkstyle được cấu hình `maxWarnings = 0`; không hạ quality gate để làm pipeline xanh. JaCoCo có phạm vi class được khai báo trong `build.gradle`, vì vậy không diễn giải ngưỡng này thành coverage 60% của toàn bộ mọi dòng source.

### 2.5. Xem báo cáo

```bash
find . -path '*/build/reports/tests/*' -type f
find . -path '*/build/reports/checkstyle/*' -type f
find . -path '*/build/reports/jacoco/*' -type f
```

Nếu có test thất bại, xem HTML report trong `*/build/reports/tests/` và XML trong `*/build/test-results/`. Không tiếp tục push release khi unit/integration test hoặc quality gate đang đỏ.

---

## 3. Chạy toàn bộ hệ thống local bằng Docker Compose

### 3.1. Kiểm tra Compose trước khi khởi động

```bash
docker compose --env-file .env \
  -f docker-compose.yml \
  -f docker-compose.local-db.yml \
  config --quiet
```

Nếu có lỗi biến bắt buộc hoặc YAML, sửa `.env`/cấu hình trước khi chạy tiếp.

### 3.2. Build image local

```bash
docker compose --env-file .env \
  -f docker-compose.yml \
  -f docker-compose.local-db.yml \
  build
```

Compose dùng tag local được cấu hình trong `.env` (`IMAGE_NAMESPACE=local`, `IMAGE_TAG=local`). Không cần push các image local này lên GHCR.

### 3.3. Khởi động core stack

```bash
docker compose --env-file .env \
  -f docker-compose.yml \
  -f docker-compose.local-db.yml \
  up -d --wait --wait-timeout 300
```

Kiểm tra container và health:

```bash
docker compose --env-file .env \
  -f docker-compose.yml \
  -f docker-compose.local-db.yml \
  ps
```

Theo dõi log:

```bash
docker compose --env-file .env \
  -f docker-compose.yml \
  -f docker-compose.local-db.yml \
  logs -f --tail=100
```

Flyway migration của từng service chạy khi service khởi động. Nếu service không healthy, kiểm tra log service đó, kết nối PostgreSQL, mật khẩu role và RabbitMQ trước khi tiếp tục.

### 3.4. Bật thêm observability local (tùy cấu hình máy)

Elasticsearch/Kibana/Grafana tiêu thụ thêm RAM. Nếu máy đủ tài nguyên, chạy chung ba file Compose để vẫn dùng đúng một Compose project:

```bash
docker compose --env-file .env \
  -f docker-compose.yml \
  -f docker-compose.local-db.yml \
  -f docker-compose.observability.yml \
  up -d --build --wait --wait-timeout 300
```

Trên Linux host, Elasticsearch cần:

```bash
sudo sysctl -w vm.max_map_count=262144
```

Nếu muốn panel container metrics, có thể bật profile cAdvisor bằng `COMPOSE_PROFILES=cadvisor` trong `.env`. cAdvisor chạy privileged và có quyền đọc thông tin container/host; chỉ bật khi hiểu rõ rủi ro và cần dùng cho demo. Mặc định nên để tắt.

### 3.5. Truy cập local

- Gateway: `http://127.0.0.1:8080`
- RabbitMQ management: `http://127.0.0.1:15672`
- Grafana: `http://127.0.0.1:3000` (nếu bật observability)
- Prometheus: `http://127.0.0.1:9090` (nếu bật observability)
- Alertmanager: `http://127.0.0.1:9093` (nếu bật observability)
- Kibana: `http://127.0.0.1:5601` (nếu bật observability)

Các cổng Actuator của từng service không publish ra host; truy cập chúng qua Docker network/Prometheus, không kỳ vọng mở trực tiếp `localhost:908x` từ máy host.

### 3.6. Dừng stack

Dừng container nhưng giữ dữ liệu volume:

```bash
docker compose --env-file .env \
  -f docker-compose.yml \
  -f docker-compose.local-db.yml \
  -f docker-compose.observability.yml \
  down
```

**Chỉ trên local khi chủ động muốn xóa dữ liệu demo:** thêm `-v`. Lệnh `down -v` xóa volume PostgreSQL/RabbitMQ/observability của Compose project, không dùng trên VPS production.

---

## 4. Kiểm thử nghiệp vụ end-to-end local

### 4.1. Smoke test đầy đủ

Đảm bảo đã nạp `.env` ở mục 1.3, core stack đang healthy, rồi chạy:

```bash
./deploy/smoke-test.sh --local-http
```

Script cần `curl`, `jq`, `openssl`. Nó dùng HTTP chỉ tới `127.0.0.1`; script từ chối HTTP không-loopback. Không dùng `curl -k` để bỏ qua chứng chỉ khi test HTTPS.

### 4.2. Luồng được smoke test kiểm tra

1. Từ chối request thiếu/sai `X-Api-Key`.
2. Từ chối token thiếu và header giả mạo role.
3. Tạo hai bệnh nhân giả lập.
4. Tạo bác sĩ và lịch làm việc.
5. Lấy khung giờ trống.
6. Đặt lịch với `Idempotency-Key`.
7. Gửi lại cùng key và xác nhận nhận lại đúng lịch cũ, không tạo lịch mới.
8. Kiểm tra bệnh nhân khác không đặt được trùng slot; kiểm tra slot đã đặt không còn hiển thị trống.
9. Xác nhận lịch hẹn.
10. Ghi nhận kết quả khám giả lập.
11. Chờ sự kiện RabbitMQ để hóa đơn tự sinh.
12. Thanh toán hai lần và xác nhận kết quả idempotent.
13. Chờ appointment chuyển `COMPLETED` và thông báo được tạo.
14. Kiểm tra RBAC/ownership giữa hai bệnh nhân.
15. Kiểm tra xung đột thời gian chồng lấn một phần.

Kết thúc thành công cần có dòng tương tự:

```text
SMOKE OK [smoke-...] — tra log trên Kibana: correlationId : "smoke-..."
```

Lưu lại `RUN_ID`/correlationId này để dùng ở phần logging.

### 4.3. Dữ liệu sau smoke test

Smoke test tạo dữ liệu giả có số điện thoại ngẫu nhiên và lịch vào ngày tương lai. Dữ liệu được lưu trong database local; chạy lặp lại không cần reset database. Không xóa volume chỉ để làm sạch nếu còn cần giữ minh chứng. Không chạy smoke test trên hệ thống có dữ liệu production thật.

### 4.4. Kiểm tra API thủ công

Cấp token ADMIN:

```bash
TOKEN="$(./deploy/issue-token.sh ADMIN)"
API="http://127.0.0.1:8080"

curl -fsS "$API/api/doctors" \
  -H "X-Api-Key: $GATEWAY_API_KEY" \
  -H "Authorization: Bearer $TOKEN"
```

Cấp token PATIENT cho một ID bệnh nhân giả lập:

```bash
PATIENT_ID="aaaaaaaa-0000-4000-8000-000000000001"
PATIENT_TOKEN="$(./deploy/issue-token.sh PATIENT "$PATIENT_ID")"
```

Token là token mô phỏng do secret cấp; ai giữ `GATEWAY_USER_TOKEN_SECRET` có thể tự cấp vai trò. Chỉ người vận hành được giữ secret này; không đưa token/secret vào Git hoặc ảnh chụp màn hình.

---

## 5. Đẩy source code lên GitHub

### 5.1. Kiểm tra trước khi commit

```bash
git status --short
git diff --check
git check-ignore -v .env
```

Xác nhận `.env` không xuất hiện trong danh sách file staged/untracked. Chỉ hai template `.env.local.example` và `.env.vps.example` được phép version control; chúng phải chỉ chứa placeholder, không chứa secret thật.

Nếu thư mục giải nén chưa có `.git`, khởi tạo repository:

```bash
git init -b main
git add .
git status --short
```

Rà soát staged files, đặc biệt file `.env`, private key, certificate, log, database dump và file build. Sau đó commit:

```bash
git commit -m "chore: prepare hospital management devops project"
```

### 5.2. Kết nối remote GitHub

Tạo repository GitHub (nên để Private nếu đây là đồ án chưa công bố), rồi:

```bash
git remote add origin https://github.com/<GITHUB_OWNER>/<REPOSITORY>.git
git remote -v
git push -u origin main
```

Nếu đã có `origin`, dùng `git remote set-url origin ...` thay cho `git remote add`.

### 5.3. Quy trình branch và Pull Request

Ví dụ phát triển một thay đổi:

```bash
git switch -c feature/<ten-thay-doi>
# sửa code
./gradlew clean build --stacktrace
./gradlew integrationTest --stacktrace
git diff --check
git add <cac-file-da-sua>
git commit -m "feat: <mo-ta-ngan>"
git push -u origin feature/<ten-thay-doi>
```

Mở Pull Request vào `main` (hoặc `develop`). CI chạy khi mở/cập nhật PR. Chờ cả build/test và Docker build + Trivy scan đạt trước khi merge.

### 5.4. Branch protection khuyến nghị

Trong GitHub → Settings → Branches/Rulesets, tạo rule cho `main`:

- Require a pull request before merging.
- Require status checks từ workflow CI (build/test và Docker build + Trivy scan).
- Chặn force push và xóa nhánh `main`.
- Khuyến khích yêu cầu review trước khi merge.

### 5.5. Demo CI chặn lỗi theo BA

Trong một branch demo riêng:

1. Thay đổi có kiểm soát một assertion trong test để test cố ý thất bại.
2. Push branch và mở PR.
3. Mở tab **Actions**: chứng minh job build/test đỏ và PR bị chặn bởi required checks.
4. Hoàn nguyên assertion.
5. Push lại, chứng minh CI xanh.
6. Chỉ merge phiên bản đã sửa và CI xanh.

Không merge test cố ý thất bại vào `main`.

---

## 6. Chuẩn bị GitHub Actions, GHCR và SSH secrets

### 6.1. GitHub Environment

Trong repository → Settings → Environments, tạo environment có tên chính xác:

```text
production
```

Có thể bật Required reviewers để cần người duyệt trước job production. Giới hạn người có quyền deploy.

### 6.2. Các secret cần cấu hình

Thêm các secret sau vào Environment `production`:

| Secret | Giá trị |
|---|---|
| `VPS_HOST` | IP hoặc hostname VPS-APP |
| `VPS_USER` | User deploy trên VPS-APP, ví dụ `deploy` |
| `VPS_PORT` | SSH port; có thể bỏ nếu dùng 22 |
| `VPS_SSH_KEY` | Private key dành riêng cho GitHub Actions |
| `VPS_KNOWN_HOSTS` | Host key đã xác minh của VPS-APP |
| `GHCR_PULL_USER` | GitHub username/package owner có quyền pull (tùy chọn) |
| `GHCR_PULL_TOKEN` | PAT có `read:packages` (tùy chọn, khuyến nghị khi GHCR private) |

Tạo SSH key riêng trên máy quản trị:

```bash
ssh-keygen -t ed25519 -C "github-actions-hospital-deploy" -f ./hospital_deploy_key -N ""
```

Cài public key vào `authorized_keys` của user `deploy` trên VPS-APP. Chỉ đưa **private key** vào GitHub Secret `VPS_SSH_KEY`; không commit key.

Lấy host key:

```bash
ssh-keyscan -p <VPS_PORT> <VPS_HOST>
```

Đối chiếu fingerprint host key với VPS qua kênh tin cậy trước khi lưu output vào `VPS_KNOWN_HOSTS`. Workflow dùng StrictHostKeyChecking, không tắt xác thực host key.

### 6.3. GHCR

- Workflow CI build image và quét Trivy, không push image.
- Sau khi CI trên `main` thành công, CD build/scan/SBOM và push bảy image (gateway + sáu service) lên GHCR.
- Tag release là full commit SHA, không dùng `latest` để deploy.
- `common-observability` là thư viện dùng trong các service, không có image độc lập.
- Nếu package private, đảm bảo VPS có thông tin đăng nhập GHCR với `read:packages`. Tạo PAT classic/fine-grained phù hợp chính sách tổ chức và lưu trong GitHub Environment Secret, không ghi vào lệnh/lịch sử terminal dạng plaintext.

**Lưu ý:** GHCR không cung cấp tag immutability như một tính năng đảm bảo tuyệt đối trong cấu hình hiện tại. Pipeline kiểm tra tag đã tồn tại và tránh push đè; người có quyền `packages: write` vẫn có thể thay đổi package/tag. Hạn chế quyền ghi package và giữ lại digest trong job summary.

---

## 7. Chuẩn bị VPS production

Production tách hai máy:

- **VPS-DB:** PostgreSQL 16, chỉ nhận kết nối từ VPS-APP.
- **VPS-APP:** Docker Compose, bảy container ứng dụng, RabbitMQ, observability, Nginx TLS edge.

Không dùng `docker-compose.local-db.yml` trên production.

### 7.1. Chuẩn bị VPS-DB

Cấu hình PostgreSQL:

1. Cài PostgreSQL 16 và bật SSL.
2. `listen_addresses` phải cho phép lắng nghe trên interface/private network phù hợp.
3. Trong `pg_hba.conf`, chỉ cho VPS-APP truy cập qua SSL, ví dụ:

```text
hostssl hospital all <VPS_APP_PRIVATE_OR_PUBLIC_IP>/32 scram-sha-256
```

4. Firewall VPS-DB chỉ mở TCP 5432 từ IP VPS-APP; không mở PostgreSQL ra toàn Internet.
5. Tạo/kiểm tra certificate PostgreSQL và cấu hình DNS/IP phù hợp. Trong `.env.vps`, `DB_SSLMODE=require`; chỉ dùng `verify-full` sau khi đã cài CA và hostname khớp certificate.

### 7.2. Tạo file `.env` cho VPS-APP

Trên VPS-APP:

```bash
sudo mkdir -p /opt/hospital
sudo chown deploy:deploy /opt/hospital
cd /opt/hospital
```

Từ máy phát triển đang có source repo, chép template lên VPS-APP:

```bash
scp .env.vps.example deploy@<VPS_APP_HOST>:/opt/hospital/.env.vps.example
```

Trên VPS-APP:

```bash
cd /opt/hospital
cp .env.vps.example .env
chmod 600 .env
```

Sau deploy đầu tiên, GitHub Actions sẽ đồng bộ `docker-compose.yml`, `docker-compose.observability.yml`, `deploy/` và `observability/` vào `/opt/hospital`; file `.env` runtime không bị đồng bộ/ghi đè.

Điền tất cả `CHANGE_ME` bằng secret riêng. Giá trị quan trọng:

- `IMAGE_NAMESPACE`: GitHub owner viết thường.
- `DB_HOST`: IP/private hostname của VPS-DB, không phải `postgres`, `localhost` hoặc `127.0.0.1`.
- `DB_PORT=5432`, `DB_NAME=hospital`, `DB_SSLMODE=require`.
- Các password role DB phải trùng với giá trị sẽ dùng khi chạy `init-schemas.sh`.
- `GATEWAY_BIND_ADDR=127.0.0.1`; không đổi thành `0.0.0.0`.
- `GATEWAY_PORT=8080`.
- `GATEWAY_API_KEY`, `GATEWAY_USER_TOKEN_SECRET`, `INTERNAL_AUTH_SECRET`, `ALERT_WEBHOOK_SECRET` phải khác nhau và đủ độ dài theo README.
- `APP_FAULT_ENABLED=false`, `APP_FAULT_ERROR_RATE=0.0`, `APP_FAULT_DELAY_MS=0` ngoài giờ demo fault injection.

Không copy `.env` vào GitHub. CD chỉ đồng bộ Compose/deploy/observability; file `.env` runtime được giữ riêng trên VPS.

### 7.3. Cài công cụ VPS-APP

Cài và kiểm tra:

- Docker Engine và Docker Compose v2.
- Nginx và Certbot.
- `rsync`, `curl`, `jq`, `openssl`, `postgresql-client`.
- User riêng `deploy`; SSH key riêng cho CI.
- Firewall chỉ mở SSH quản trị có kiểm soát, TCP 80 và 443 từ Internet. Không mở 8080, cổng microservice, RabbitMQ management, Grafana, Prometheus, Alertmanager hoặc Kibana ra Internet.

Elasticsearch cần thiết lập sysctl:

```bash
sudo sysctl -w vm.max_map_count=262144
echo 'vm.max_map_count=262144' | sudo tee /etc/sysctl.d/99-hospital-elasticsearch.conf
sudo sysctl --system
```

User `deploy` cần quyền chạy Docker theo thiết kế hiện tại. Thành viên nhóm `docker` có quyền tương đương root trên host; chỉ cấp cho tài khoản vận hành tin cậy.

### 7.4. Khởi tạo database/schema/role trên VPS-DB

File `deploy/postgres/init-schemas.sh` tạo database `hospital`, extension `btree_gist`, sáu role/schema service và role `hospital_monitor`. Không thay đổi schema nghiệp vụ; Flyway từng service tự tạo bảng khi ứng dụng khởi động.

Có thể chạy script từ VPS-APP (có `psql`) sau khi đã chép script lên máy. Ví dụ chép từ máy phát triển:

```bash
scp deploy/postgres/init-schemas.sh deploy@<VPS_APP_HOST>:/tmp/init-schemas.sh
```

Trên VPS-APP, nạp các password role đã cấu hình trong `/opt/hospital/.env`:

```bash
cd /opt/hospital
set -a
. ./.env
set +a
export PGHOST="$DB_HOST"
export PGPORT="$DB_PORT"
export PGUSER=postgres
read -rsp 'PostgreSQL superuser password: ' PGPASSWORD
echo
export PGPASSWORD
bash /tmp/init-schemas.sh
unset PGPASSWORD
```

Chạy một lần trước lần deploy đầu tiên. Chỉ thực hiện qua kết nối SSL và mạng được firewall giới hạn. Script có thể chạy lại để đồng bộ/đổi password role, nhưng bảo vệ superuser password như secret đặc quyền.

### 7.5. Đăng nhập GHCR trên VPS

Với package private, tạo PAT có `read:packages`, sau đó đăng nhập trên VPS-APP:

```bash
printf '%s' '<GHCR_READ_PACKAGES_TOKEN>' | \
  docker login ghcr.io -u '<GITHUB_USERNAME>' --password-stdin
```

Không lưu token trong shell history. Ưu tiên dùng secret manager/credential helper và hạn chế quyền token. GitHub Actions CD cũng có bước đăng nhập GHCR trên VPS bằng secret đã cấu hình.

---

## 8. Cấu hình HTTPS reverse proxy Nginx

### 8.1. DNS và firewall

1. Tạo DNS A record `hospital.<domain>` trỏ tới VPS-APP.
2. Mở inbound TCP 80 và 443.
3. Giữ gateway chỉ bind `127.0.0.1:8080`.
4. Không mở cổng 8080 ra Internet.

### 8.2. Cấp certificate ACME

Trên VPS-APP, tạo webroot:

```bash
sudo mkdir -p /var/www/certbot
sudo chown -R www-data:www-data /var/www/certbot
```

Từ source repo, thay `hospital.example.com` bằng domain thật trong `deploy/proxy/nginx/acme-bootstrap.conf.example`, sau đó cài vào Nginx:

```bash
sudo cp deploy/proxy/nginx/acme-bootstrap.conf.example \
  /etc/nginx/sites-available/hospital-acme
sudo ln -sfn /etc/nginx/sites-available/hospital-acme \
  /etc/nginx/sites-enabled/hospital-acme
sudo nginx -t
sudo systemctl reload nginx
```

Cấp chứng chỉ:

```bash
sudo certbot certonly --webroot \
  -w /var/www/certbot \
  -d hospital.<domain>
```

### 8.3. Bật reverse proxy HTTPS

Thay domain trong `deploy/proxy/nginx/hospital.conf.example` rồi cài:

```bash
sudo cp deploy/proxy/nginx/hospital.conf.example \
  /etc/nginx/sites-available/hospital
sudo ln -sfn /etc/nginx/sites-available/hospital \
  /etc/nginx/sites-enabled/hospital
sudo rm -f /etc/nginx/sites-enabled/hospital-acme
sudo nginx -t
sudo systemctl reload nginx
```

Cấu hình mẫu:

- HTTP 80 redirect sang HTTPS 443, nhưng vẫn phục vụ ACME challenge.
- HTTPS dùng TLS 1.2/1.3.
- `proxy_pass` tới `http://127.0.0.1:8080`.
- Có `client_max_body_size 1m` phù hợp giới hạn body HMAC hiện tại.

Sau khi `.env` được cấu hình `GATEWAY_BIND_ADDR=127.0.0.1`, chạy lại stack/deploy để Docker publish gateway đúng loopback. Kiểm tra:

```bash
curl -I https://hospital.<domain>
curl -I http://127.0.0.1:8080
```

Không dùng `curl -k`; lỗi certificate phải được sửa ở DNS, Certbot, Nginx hoặc trust store.

---

## 9. Deploy release bằng GitHub Actions

### 9.1. Luồng tự động

1. Mở PR → CI chạy build, unit test, Checkstyle, JaCoCo, integration test, Docker build và Trivy scan.
2. Merge vào `main`.
3. CI trên `main` hoàn tất thành công.
4. CD tự chạy: build bảy image, Trivy scan, tạo SBOM, push GHCR với tag full commit SHA.
5. CD kết nối VPS qua SSH và host key đã ghim.
6. CD đồng bộ Compose/deploy/observability vào `/opt/hospital`.
7. VPS pull image, chạy `docker compose up --wait`, healthcheck, sau đó smoke test qua loopback.
8. Smoke test đạt → release được ghi vào `.deployed_tag`, `.previous_tag`, `releases.log`.
9. Smoke test lỗi → script in log và tự rollback về tag trước nếu đã tồn tại.

### 9.2. Theo dõi pipeline

Trong GitHub → Actions:

- CI: xem `Build & test`, `Docker build + Trivy scan (...)`.
- Artifacts: tải test report và Trivy report.
- CD: kiểm tra build/scan/SBOM/push GHCR/deploy/smoke test.
- Job summary: lưu commit SHA, tag và digest image.

### 9.3. Kiểm tra VPS sau deploy

Lần deploy đầu tiên chưa có tag trước để rollback; nếu smoke test không đạt, cần sửa nguyên nhân rồi chạy lại release. Các lần sau, `deploy.sh` có thể tự rollback về tag đã lưu.

SSH vào VPS-APP:

```bash
ssh deploy@<VPS_APP_HOST>
cd /opt/hospital
./deploy/deploy.sh status
docker compose ps
docker compose logs --tail=100 api-gateway
```

Nếu service chưa healthy:

```bash
docker compose logs --tail=200 <service-name>
docker compose ps
```

Kiểm tra DB hostname/port/SSL, password role, RabbitMQ và Flyway log. Không bật cổng Actuator ra Internet để debug.

### 9.4. Smoke test qua HTTPS edge

Có thể chạy từ máy quản trị (đã nạp các biến secret tương ứng an toàn) hoặc ngay trên VPS-APP:

```bash
set -a
. /opt/hospital/.env
set +a
./deploy/smoke-test.sh --tls https://hospital.<domain>
```

Local HTTP rõ ràng chỉ dùng loopback:

```bash
./deploy/smoke-test.sh --local-http
```

`deploy.sh` tự dùng `--local-http` từ bên trong VPS vì request tới loopback gateway, không đi ra Internet.

---

## 10. Kiểm thử monitoring, alert và centralized logging

### 10.1. Khởi động observability trên VPS

CD đồng bộ `docker-compose.observability.yml` và thư mục `observability/`. Đảm bảo `.env` có `GRAFANA_ADMIN_PASSWORD`, `MONITOR_DB_PASSWORD`, `ALERT_WEBHOOK_SECRET` và DB endpoint đúng.

Stack observability có thể được bật cùng core stack bằng Compose overlay:

```bash
cd /opt/hospital
docker compose --env-file .env \
  -f docker-compose.yml \
  -f docker-compose.observability.yml \
  up -d
```

cAdvisor mặc định tắt; chỉ bật nếu chấp nhận quyền privileged và thực sự cần dashboard container-level. Với lệnh quản lý trên VPS, phải dùng đúng các Compose file của stack đã triển khai để tránh tạo project/container khác.

### 10.2. SSH tunnel vào các UI nội bộ

Từ máy quản trị:

```bash
ssh -N \
  -L 3000:127.0.0.1:3000 \
  -L 5601:127.0.0.1:5601 \
  -L 9090:127.0.0.1:9090 \
  -L 9093:127.0.0.1:9093 \
  deploy@<VPS_APP_HOST>
```

Mở trên máy quản trị:

| Công cụ | URL | Nội dung cần kiểm tra |
|---|---|---|
| Grafana | `http://127.0.0.1:3000` | Overview, Service detail, Infrastructure |
| Kibana | `http://127.0.0.1:5601` | Discover, data view `hospital-logs-*` |
| Prometheus | `http://127.0.0.1:9090` | Targets, metrics, rules/alerts |
| Alertmanager | `http://127.0.0.1:9093` | Alerts và receiver webhook |

### 10.3. Tạo traffic để dashboard có dữ liệu

Chạy smoke test qua TLS hoặc gửi request nghiệp vụ hợp lệ. Sau đó vào Grafana:

- **Overview:** tổng quan request/error, trạng thái service và nghiệp vụ.
- **Service detail:** chọn service cần phân tích; theo dõi request rate, latency, error rate, JVM/health.
- **Infrastructure:** CPU, memory, node, PostgreSQL/RabbitMQ/container metrics tùy exporter/profile đã bật.

Nếu dashboard không có dữ liệu:

1. Kiểm tra Prometheus → Status → Targets.
2. Kiểm tra từng service có endpoint Actuator/Prometheus trong Docker network.
3. Kiểm tra `docker compose ps` và log Prometheus/exporter.
4. Nếu chỉ panel cAdvisor trống, xác nhận profile `cadvisor` đang tắt theo mặc định; không kết luận toàn bộ monitoring lỗi chỉ từ panel đó.

### 10.4. Truy vết correlationId trên Kibana

Sau smoke test, lấy giá trị `smoke-...` được in ở cuối output. Mở Kibana → Discover → data view `hospital-logs-*`, nhập:

```text
correlationId : "smoke-..."
```

Kiểm tra log được chuẩn hóa có `timestamp`, `service`, `level`, `correlationId`, `message`. Có thể lọc riêng lỗi:

```text
service : "billing-service" and level : "ERROR"
```

Đây là minh chứng centralized logging và truy vết xuyên dịch vụ. Không đưa nội dung chẩn đoán/triệu chứng thật vào log hoặc dữ liệu demo.

---

## 11. Kiểm thử lỗi service và khả năng phục hồi

**Chỉ chạy trong môi trường demo/local hoặc khung giờ kiểm thử đã được phê duyệt. Không cố ý làm dừng service production đang phục vụ người dùng.**

### 11.1. Mô phỏng service down

Trên VPS-APP/local:

```bash
docker stop hospital-doctor-service
```

Theo dõi:

- Prometheus: alert `ServiceDown` sau khoảng thời gian đánh giá rule.
- Alertmanager: alert được route tới webhook notification-service.
- Kibana: tìm log `alert_received`/correlation hoặc log liên quan.
- Grafana: dashboard Service detail phản ánh trạng thái/ảnh hưởng.
- API cần gọi doctor-service có thể trả `503 DOWNSTREAM_UNAVAILABLE` sau timeout/retry giới hạn.

Khôi phục ngay sau khi thu thập minh chứng:

```bash
docker start hospital-doctor-service
```

Chờ container healthy, kiểm tra alert được resolve và chạy lại smoke test.

### 11.2. Fault injection có kiểm soát

Fault injection mặc định tắt. Chỉ bật trong môi trường demo:

1. Ghi lại trạng thái `.env` trước khi thay đổi.
2. Đặt `APP_FAULT_ENABLED=true` và `APP_FAULT_ERROR_RATE` phù hợp; ví dụ 0.5 để mô phỏng lỗi một phần.
3. Recreate/restart các application service để nhận env mới bằng đúng Compose command của stack.
4. Tạo traffic, quan sát `HighErrorRate`, error rate và logs.
5. Đặt lại `APP_FAULT_ENABLED=false`, `APP_FAULT_ERROR_RATE=0.0`, `APP_FAULT_DELAY_MS=0`.
6. Recreate service, xác nhận hệ thống phục hồi và smoke test xanh.

Không để fault injection bật sau khi kết thúc buổi demo.

---

## 12. Kiểm thử release lỗi và rollback theo BA

### 12.1. Chuẩn bị

- Đảm bảo đã có ít nhất một release tốt đang chạy và `.previous_tag`/`.deployed_tag` được ghi.
- Xác nhận smoke test bình thường đang xanh.
- Có người vận hành theo dõi VPS, Actions, Grafana và Kibana.
- Chỉ dùng môi trường demo hoặc thời gian bảo trì đã thống nhất.

### 12.2. Mô phỏng release lỗi qua workflow

Trong GitHub → Actions → workflow **CD** → Run workflow:

1. Chọn branch/ref `main`.
2. Bật input `simulate_faulty_release`.
3. Chạy workflow.
4. CD build/scan/push release có fault injection.
5. `deploy.sh` triển khai và chạy smoke test.
6. Smoke test phải thất bại; script in log và rollback về tag trước.
7. Mở job summary và log VPS để chứng minh lần deploy lỗi bị chặn, sau đó bản cũ được khôi phục.

**Cảnh báo:** thao tác này cố ý tạo release lỗi và tác động môi trường đích của Environment `production`. Không chạy trên production có người dùng/dữ liệu thật. Workflow manual dispatch phải được giới hạn quyền và chỉ chọn ref đã được kiểm soát.

### 12.3. Rollback thủ công

Qua GitHub Actions → **Rollback**:

- Để trống `target_tag` để quay về tag trước đó; hoặc
- Nhập full commit SHA/tag release cũ hợp lệ.

Hoặc SSH vào VPS:

```bash
cd /opt/hospital
./deploy/deploy.sh status
./deploy/deploy.sh rollback
```

Rollback về tag chỉ định:

```bash
./deploy/deploy.sh rollback <FULL_COMMIT_SHA>
```

Script sẽ pull tag, chờ healthcheck và chạy smoke test ở chế độ rollback tương thích. Nếu rollback cũng smoke fail, cần xử lý thủ công và xem log.

---

## 13. Các lệnh chẩn đoán thường dùng

### 13.1. Trạng thái container

```bash
# Production core + observability
cd /opt/hospital
docker compose --env-file .env \
  -f docker-compose.yml \
  -f docker-compose.observability.yml ps

docker ps --format 'table {{.Names}}\t{{.Status}}\t{{.Ports}}'
```

### 13.2. Log theo service

```bash
# Production core + observability
cd /opt/hospital
docker compose --env-file .env \
  -f docker-compose.yml \
  -f docker-compose.observability.yml logs --tail=200 api-gateway

docker compose --env-file .env \
  -f docker-compose.yml \
  -f docker-compose.observability.yml logs --tail=200 appointment-service billing-service notification-service
```

### 13.3. Kiểm tra cấu hình Compose

```bash
docker compose --env-file .env config --quiet
```

Khi dùng nhiều overlay, truyền đầy đủ `-f` theo đúng stack. Không chạy `docker compose down -v` trên production.

### 13.4. Lỗi phổ biến

| Hiện tượng | Hướng kiểm tra |
|---|---|
| `./gradlew` không tải được Gradle | Kiểm tra DNS, proxy, outbound HTTPS tới `services.gradle.org`; không vội đổi wrapper version |
| Docker build lỗi | Xem Docker daemon, disk, build context và log build |
| DB connection refused | Kiểm tra `DB_HOST`, route/firewall, PostgreSQL listen address, `pg_hba.conf` và SSL |
| Service migration fail | Xem Flyway log, role/schema, quyền `btree_gist`, credential đúng service |
| `401 UNAUTHORIZED` | Kiểm tra `X-Api-Key`, Bearer token, secret và đồng bộ thời gian host/container |
| `403 ACCESS_DENIED` | Kiểm tra role, ownership và userId token với ID bản ghi giả lập |
| `503 GATEWAY_MISCONFIGURED` | Kiểm tra `GATEWAY_API_KEY` còn placeholder/rỗng không |
| `503 DOWNSTREAM_UNAVAILABLE` | Xem service downstream, healthcheck, timeout/retry và RabbitMQ nếu liên quan |
| Hóa đơn/thông báo không xuất hiện | Kiểm tra RabbitMQ queues/bindings, DLQ, outbox và log consumer |
| Elasticsearch không khởi động | Kiểm tra `vm.max_map_count`, RAM, volume và log container |
| Grafana panel trống | Kiểm tra Prometheus Targets, metric query, scrape và traffic; cAdvisor mặc định tắt |
| Kibana không thấy log | Kiểm tra Fluent Bit, Elasticsearch, data view và thời gian ingest |
| HTTPS lỗi | Kiểm tra DNS, certificate/renewal, Nginx `nginx -t`, firewall 80/443 và gateway bind loopback |
| Smoke test fail sau deploy | Đọc response/log trong output, `releases.log`, `deploy.sh status`; xác nhận auto rollback |

---

## 14. Checklist tổng duyệt trước khi nộp/bảo vệ

### Source và bảo mật

- [ ] Không có `.env` runtime, token, private key, certificate private hoặc database dump trong Git.
- [ ] `.env.local.example` và `.env.vps.example` chỉ chứa placeholder.
- [ ] VPS giữ `GATEWAY_BIND_ADDR=127.0.0.1`; chỉ Nginx mở HTTPS ra ngoài.
- [ ] PostgreSQL chỉ cho VPS-APP truy cập qua SSL; role/schema được phân tách.
- [ ] Cả 6 service, gateway và RabbitMQ healthy.
- [ ] Không sử dụng dữ liệu bệnh nhân thật.

### Build và CI/CD

- [ ] `./gradlew clean build --stacktrace` xanh.
- [ ] `./gradlew integrationTest --stacktrace` xanh.
- [ ] JaCoCo/Checkstyle xanh, `maxWarnings = 0` không bị hạ.
- [ ] CI được chứng minh chặn một PR có test lỗi.
- [ ] CI xanh sau khi sửa test.
- [ ] Trivy scan không có HIGH/CRITICAL có bản vá bị policy chặn.
- [ ] CD push đủ image lên GHCR với tag commit SHA.
- [ ] VPS deploy xong, healthcheck và smoke test thành công.
- [ ] Có release trước đó để chứng minh rollback.

### Nghiệp vụ và resilience

- [ ] Tạo bệnh nhân/bác sĩ/ca làm việc giả lập.
- [ ] Lấy giờ trống và đặt lịch thành công.
- [ ] Gửi lại cùng Idempotency-Key không tạo lịch thứ hai.
- [ ] Đặt trùng/chồng lấn bị từ chối đúng mã lỗi.
- [ ] Xác nhận lịch, ghi nhận khám, sinh hóa đơn qua sự kiện, thanh toán.
- [ ] Appointment hoàn tất và notification được tạo.
- [ ] RBAC không cho bệnh nhân đọc dữ liệu bệnh nhân khác.
- [ ] Service-down test có alert và phục hồi.

### Observability và demo

- [ ] Prometheus Targets đang UP cho các thành phần được bật.
- [ ] Grafana Overview/Service detail/Infrastructure có metrics sau khi phát sinh traffic.
- [ ] Alert test được nhìn thấy ở Prometheus/Alertmanager.
- [ ] Kibana tìm thấy chuỗi log qua correlationId smoke test.
- [ ] Có minh chứng release lỗi có kiểm soát bị smoke test chặn và rollback.
- [ ] Đã tắt fault injection sau demo.
- [ ] Lưu lại URL/ảnh chụp Actions, GHCR, Grafana, Kibana và log release; che toàn bộ secret/token.

---

## 15. Đối chiếu nhanh với đề cương BA

| Yêu cầu BA | Phần trong runbook |
|---|---|
| Mục 3 – 6 microservices và trách nhiệm | 0.1, 4.2 |
| Mục 4 – Luồng nghiệp vụ chính | 4.2, 4.4 |
| Mục 5 – REST, broker, DB ownership, health/metrics/log | 0.1, 7.1–7.4, 10 |
| Mục 6 – Java 21, Gradle, Docker, GHCR, CI/CD, Prometheus/Grafana/EFK, Trivy | 1, 2, 3, 5, 6, 9, 10 |
| Mục 7.1 – Source control | 5 |
| Mục 7.2 – CI | 2, 5.5, 6 |
| Mục 7.3 – CD, smoke test, rollback | 6, 9, 12 |
| Mục 7.4 – Docker và cấu hình | 1.3, 3, 7, 8 |
| Mục 7.5 – Monitoring và alert | 10, 11 |
| Mục 7.6 – Logging/Correlation ID | 10.4 |
| Mục 7.7 – Test, timeout/retry, idempotency, recovery | 2, 4, 11, 12 |
| Mục 8 – Kịch bản demo bắt buộc | 5.5, 9, 10, 11, 12 |
| Mục 9 – Rủi ro kỹ thuật | 1.3, 7, 8, 11, 13 |
| Mục 10 – Sản phẩm bàn giao | 5, 6, 9, 10, 14 |
| Mục 11 – Tiêu chí đánh giá 100 điểm | Checklist ở mục 14 và bảng này |

---

## 16. Nguyên tắc kết thúc

1. Không deploy khi CI đỏ hoặc Trivy policy không đạt.
2. Không dùng local DB overlay trên VPS production.
3. Không expose gateway, service management ports, PostgreSQL, RabbitMQ management, Grafana, Prometheus hoặc Kibana trực tiếp ra Internet.
4. Không đưa secret vào Git, log, command history hoặc ảnh chụp màn hình.
5. Không chạy fault injection/rollback demo trên production có dữ liệu hoặc người dùng thật.
6. Không tuyên bố “đã chạy thành công” nếu chưa lưu được bằng chứng thực tế từ lệnh, workflow hoặc dashboard.

**Runbook này là hướng dẫn thao tác. Trạng thái đạt của từng bước chỉ được xác nhận sau khi chạy thành công trên môi trường tương ứng.**
