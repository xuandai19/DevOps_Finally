package com.hospital.common.security;

/** Quy tắc chung để từ chối secret rỗng hoặc còn placeholder (fail-closed). */
public final class Secrets {

    public static final int MIN_SIGNING_SECRET_LENGTH = 32;

    private Secrets() {
    }

    public static boolean isMissingOrPlaceholder(String value) {
        return value == null || value.isBlank() || value.contains("CHANGE_ME") || value.startsWith("${");
    }

    /** Dùng cho secret ký HMAC: sai cấu hình thì service không được khởi động. */
    public static String requireSigningSecret(String value, String name) {
        if (isMissingOrPlaceholder(value) || value.length() < MIN_SIGNING_SECRET_LENGTH) {
            throw new IllegalStateException(name + " thiếu, còn placeholder hoặc ngắn hơn "
                    + MIN_SIGNING_SECRET_LENGTH + " ký tự");
        }
        return value;
    }
}
