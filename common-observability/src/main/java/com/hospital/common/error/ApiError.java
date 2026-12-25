package com.hospital.common.error;

import java.time.Instant;
import java.util.List;

/** Cấu trúc lỗi thống nhất của mọi REST API. */
public record ApiError(Instant timestamp, int status, String code, String message, String path,
                       String correlationId, List<String> details) {
}
