-- Thêm trạng thái FAILED cho khóa idempotency.
ALTER TABLE idempotency_keys DROP CONSTRAINT idempotency_keys_status_check;
ALTER TABLE idempotency_keys ADD CONSTRAINT idempotency_keys_status_check
    CHECK (status IN ('IN_PROGRESS', 'COMPLETED', 'FAILED'));
