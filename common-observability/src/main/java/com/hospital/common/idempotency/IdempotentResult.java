package com.hospital.common.idempotency;

/** Kết quả của một thao tác idempotent; replayed=true nghĩa là trả lại kết quả đã lưu của lần gọi trước. */
public record IdempotentResult<T>(T value, boolean replayed) {
}
