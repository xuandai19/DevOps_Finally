# Quy tắc đóng góp

## Tổ chức repository: Monorepo
Một repository chứa toàn bộ 8 module để: một Pull Request có thể sửa đồng thời nhiều service và thư viện
dùng chung (`common-observability`), một pipeline CI/CD duy nhất, tag image đồng nhất theo commit SHA
(mọi service cùng một phiên bản → rollback đơn giản). Ranh giới dữ liệu vẫn giữ nguyên: mỗi service
có schema + role PostgreSQL riêng, không truy cập DB của service khác.

## Quy trình
1. Tạo nhánh từ `main`: `feature/<mô-tả-ngắn>`, `fix/<mô-tả>`, `chore/<mô-tả>`.
2. Commit nhỏ, đúng quy ước bên dưới; push và mở Pull Request vào `main`.
3. CI (`CI` workflow) phải xanh: build, unit test, integration test, Checkstyle, Docker build + Trivy.
4. Cần ít nhất 1 review duyệt; dùng **Squash and merge**.
5. Merge vào `main` sẽ kích hoạt CD: build → Trivy → push GHCR → deploy → smoke test → rollback nếu lỗi.

Thiết lập branch protection cho `main`: bắt buộc PR, bắt buộc review, bắt buộc status check
`Build & test` và `Docker build + Trivy scan`, cấm force-push.

## Quy ước commit (Conventional Commits)
`<type>(<scope>): <mô tả ngắn, thể mệnh lệnh>`

- type: `feat`, `fix`, `refactor`, `test`, `docs`, `build`, `ci`, `chore`, `perf`
- scope: tên service (`appointment`, `billing`, `gateway`, `common`, `infra`...)
- Ví dụ: `fix(appointment): chặn đặt trùng khi hai request đồng thời`

## Quy tắc mã nguồn
- Không commit secret/mật khẩu/token; chỉ dùng biến môi trường (`.env` đã nằm trong `.gitignore`).
- Endpoint mới phải kiểm tra role/ownership bằng `CurrentUser` và có web test cho trường hợp bị từ chối.
- Không log dữ liệu cá nhân (họ tên, SĐT, chẩn đoán); chỉ log ID.
- Không sửa file migration Flyway đã merge; thêm file `V<n+1>__...sql` mới.
- Thao tác có nguy cơ bị gửi lặp phải idempotent (Idempotency-Key hoặc ràng buộc unique).
- Gọi service khác phải có timeout + retry có giới hạn (`RemoteCallerFactory`).
