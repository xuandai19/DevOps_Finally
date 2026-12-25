package com.hospital.common.correlation;

import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.MDC;

/**
 * Hằng số và tiện ích cho Correlation ID (header X-Correlation-Id, khóa MDC correlationId).
 */
public final class CorrelationIds {

    public static final String HEADER = "X-Correlation-Id";
    public static final String MDC_KEY = "correlationId";

    private static final Pattern VALID = Pattern.compile("^[A-Za-z0-9._-]{1,64}$");

    private CorrelationIds() {
    }

    /** Dùng lại ID hợp lệ do client gửi, ngược lại sinh ID mới (chống log injection). */
    public static String resolve(String incoming) {
        if (incoming != null) {
            String trimmed = incoming.trim();
            if (VALID.matcher(trimmed).matches()) {
                return trimmed;
            }
        }
        return generate();
    }

    public static String generate() {
        return UUID.randomUUID().toString();
    }

    public static String current() {
        return MDC.get(MDC_KEY);
    }
}
