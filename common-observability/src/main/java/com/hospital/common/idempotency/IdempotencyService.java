package com.hospital.common.idempotency;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hospital.common.error.BusinessException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionOperations;

/**
 * Idempotency theo header Idempotency-Key, lưu trong bảng idempotency_keys của chính service.
 *
 * <p>Vòng đời khóa: IN_PROGRESS → COMPLETED hoặc FAILED. Khóa được chiếm và commit ngay để request song song
 * nhìn thấy (409). Phần ghi nghiệp vụ và việc chuyển sang COMPLETED nằm trong CÙNG một transaction, nên process
 * chết giữa chừng thì cả hai cùng rollback: khóa còn IN_PROGRESS, được chiếm lại sau {@code staleAfter} mà
 * không nhân đôi nghiệp vụ. Dòng khóa được SELECT ... FOR UPDATE trước khi ghi, nên chủ cũ bị coi là "chết"
 * nhưng thực ra chỉ chậm cũng không thể ghi lần thứ hai.</p>
 */
public class IdempotencyService {

    public static final String HEADER = "Idempotency-Key";

    private static final Logger LOG = LoggerFactory.getLogger(IdempotencyService.class);
    private static final int MAX_KEY_LENGTH = 128;
    private static final String STATUS_COMPLETED = "COMPLETED";
    private static final String STATUS_FAILED = "FAILED";

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final Duration staleAfter;
    private final TransactionOperations tx;

    public IdempotencyService(JdbcTemplate jdbc, ObjectMapper mapper, Duration staleAfter,
                              TransactionOperations tx) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.staleAfter = staleAfter;
        this.tx = tx;
    }

    /** Thao tác chỉ đụng DB: toàn bộ {@code action} chạy trong transaction. */
    public <T> IdempotentResult<T> execute(String scope, String key, String requestHash,
                                           Class<T> responseType, Supplier<T> action) {
        return execute(scope, key, requestHash, responseType, () -> null, ignored -> action.get());
    }

    /**
     * @param prepare chạy NGOÀI transaction (gọi REST, validate), không được ghi dữ liệu
     * @param write   ghi nghiệp vụ; chạy trong cùng transaction với việc đánh dấu COMPLETED
     */
    public <P, T> IdempotentResult<T> execute(String scope, String key, String requestHash, Class<T> responseType,
                                              Supplier<P> prepare, Function<P, T> write) {
        validateKey(key);
        Optional<T> replay = claim(scope, key, requestHash, responseType);
        if (replay.isPresent()) {
            return new IdempotentResult<>(replay.get(), true);
        }
        try {
            P prepared = prepare.get();
            return tx.execute(status -> {
                Row row = find(scope, key, true).orElseThrow(IdempotencyService::inProgress);
                if (STATUS_COMPLETED.equals(row.status())) {
                    return new IdempotentResult<>(read(row.responseBody(), responseType), true);
                }
                T result = write.apply(prepared);
                jdbc.update("UPDATE idempotency_keys SET status = 'COMPLETED', response_body = ?, "
                        + "updated_at = now() WHERE scope = ? AND idem_key = ?", write(result), scope, key);
                return new IdempotentResult<>(result, false);
            });
        } catch (RuntimeException ex) {
            markFailed(scope, key);
            throw ex;
        }
    }

    /** Trả về response cũ nếu đã COMPLETED; rỗng nếu request này giành được quyền xử lý; ngược lại ném lỗi. */
    private <T> Optional<T> claim(String scope, String key, String requestHash, Class<T> responseType) {
        if (tryAcquire(scope, key, requestHash)) {
            return Optional.empty();
        }
        Optional<Row> existing = find(scope, key, false);
        if (existing.isEmpty()) {
            // Khóa vừa bị dọn: thử chiếm lại đúng một lần.
            if (!tryAcquire(scope, key, requestHash)) {
                throw inProgress();
            }
            return Optional.empty();
        }
        Row row = existing.get();
        if (!row.requestHash().equals(requestHash)) {
            throw BusinessException.unprocessable("IDEMPOTENCY_KEY_REUSED",
                    "Idempotency-Key này đã được dùng cho một yêu cầu có nội dung khác");
        }
        if (STATUS_COMPLETED.equals(row.status())) {
            LOG.info("idempotent_replay scope={} key={}", scope, key);
            return Optional.of(read(row.responseBody(), responseType));
        }
        boolean claimed = STATUS_FAILED.equals(row.status()) ? retryFailed(scope, key) : takeOverIfStale(scope, key);
        if (!claimed) {
            throw inProgress();
        }
        return Optional.empty();
    }

    private Optional<Row> find(String scope, String key, boolean forUpdate) {
        String sql = "SELECT request_hash, status, response_body FROM idempotency_keys "
                + "WHERE scope = ? AND idem_key = ?" + (forUpdate ? " FOR UPDATE" : "");
        List<Row> rows = jdbc.query(sql, (rs, i) -> new Row(rs.getString("request_hash"), rs.getString("status"),
                rs.getString("response_body")), scope, key);
        return rows.stream().findFirst();
    }

    private void markFailed(String scope, String key) {
        try {
            // Chỉ đổi IN_PROGRESS: nếu commit thực ra đã thành công thì khóa đã là COMPLETED và được giữ nguyên.
            jdbc.update("UPDATE idempotency_keys SET status = 'FAILED', updated_at = now() "
                    + "WHERE scope = ? AND idem_key = ? AND status = 'IN_PROGRESS'", scope, key);
        } catch (RuntimeException ex) {
            // DB đang lỗi: khóa ở IN_PROGRESS và sẽ được chiếm lại khi stale; không che lỗi gốc.
            LOG.warn("idempotency_mark_failed_error scope={} key={} error={}", scope, key, ex.toString());
        }
    }

    /** Băm SHA-256 nội dung request (đã chuẩn hóa thành JSON) để phát hiện tái sử dụng key sai. */
    public String hash(Object request) {
        try {
            byte[] json = mapper.writeValueAsString(request).getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json));
        } catch (JsonProcessingException | NoSuchAlgorithmException e) {
            throw new IllegalStateException("Không băm được request", e);
        }
    }

    /** Xóa các khóa cũ hơn thời hạn lưu giữ; trả về số bản ghi đã xóa. */
    public int purgeOlderThan(Duration retention) {
        return jdbc.update("DELETE FROM idempotency_keys WHERE created_at < now() - make_interval(secs => ?)",
                (double) retention.toSeconds());
    }

    private boolean tryAcquire(String scope, String key, String requestHash) {
        return jdbc.update("INSERT INTO idempotency_keys (scope, idem_key, request_hash, status) "
                + "VALUES (?, ?, ?, 'IN_PROGRESS') ON CONFLICT (scope, idem_key) DO NOTHING",
                scope, key, requestHash) == 1;
    }

    private boolean retryFailed(String scope, String key) {
        return jdbc.update("UPDATE idempotency_keys SET status = 'IN_PROGRESS', updated_at = now() "
                + "WHERE scope = ? AND idem_key = ? AND status = 'FAILED'", scope, key) == 1;
    }

    /** Khóa IN_PROGRESS quá lâu (process chết giữa chừng) được phép chiếm lại. */
    private boolean takeOverIfStale(String scope, String key) {
        return jdbc.update("UPDATE idempotency_keys SET updated_at = now() WHERE scope = ? AND idem_key = ? "
                + "AND status = 'IN_PROGRESS' AND updated_at < now() - make_interval(secs => ?)",
                scope, key, (double) staleAfter.toSeconds()) == 1;
    }

    private static void validateKey(String key) {
        if (key == null || key.isBlank() || key.length() > MAX_KEY_LENGTH || !key.matches("[\\x21-\\x7E]+")) {
            throw BusinessException.badRequest("IDEMPOTENCY_KEY_INVALID",
                    "Idempotency-Key phải gồm 1-128 ký tự ASCII hiển thị được, không chứa khoảng trắng");
        }
    }

    private static BusinessException inProgress() {
        return BusinessException.conflict("IDEMPOTENCY_IN_PROGRESS",
                "Yêu cầu với Idempotency-Key này đang được xử lý, vui lòng thử lại sau");
    }

    private String write(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Không serialize được response để lưu idempotency", e);
        }
    }

    private <T> T read(String json, Class<T> type) {
        try {
            return mapper.readValue(json, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Không đọc được response idempotency đã lưu", e);
        }
    }

    private record Row(String requestHash, String status, String responseBody) {
    }
}
