package com.hospital.common.security;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

/** Ký/xác minh danh tính nội bộ bằng HMAC-SHA256, ràng buộc toàn bộ HTTP request. */
public class InternalAuth {

    public static final String USER_ID_HEADER = "X-User-Id";
    public static final String ROLE_HEADER = "X-User-Role";
    public static final String TIMESTAMP_HEADER = "X-Auth-Timestamp";
    public static final String NONCE_HEADER = "X-Auth-Nonce";
    public static final String SIGNATURE_HEADER = "X-Auth-Signature";
    /** Danh tính dùng cho lời gọi service → service. */
    public static final UUID SERVICE_ID = new UUID(0L, 1L);
    public static final Duration MAX_SKEW = Duration.ofSeconds(60);
    public static final int MAX_SIGNED_BODY_BYTES = 1_048_576;

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Pattern NONCE_PATTERN = Pattern.compile("[0-9a-f]{64}");
    private static final int MAX_TRACKED_NONCES = 100_000;
    private static final int CLEANUP_INTERVAL = 256;

    private final String secret;
    private final Clock clock;
    private final ConcurrentMap<String, Long> usedNonces = new ConcurrentHashMap<>();
    private final AtomicLong verificationCount = new AtomicLong();

    public InternalAuth(String secret) {
        this(secret, Clock.systemUTC());
    }

    public InternalAuth(String secret, Clock clock) {
        this.secret = Secrets.requireSigningSecret(secret, "INTERNAL_AUTH_SECRET");
        this.clock = clock;
    }

    /** Tạo header ký phiên bản v2 cho method/path/query/body cụ thể. */
    public Map<String, String> sign(String method, String rawPath, String rawQuery, byte[] body,
                                    UUID userId, Role role) {
        String timestamp = Long.toString(clock.instant().getEpochSecond());
        String nonce = newNonce();
        String user = userId.toString();
        String roleName = role.name();
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put(USER_ID_HEADER, user);
        headers.put(ROLE_HEADER, roleName);
        headers.put(TIMESTAMP_HEADER, timestamp);
        headers.put(NONCE_HEADER, nonce);
        headers.put(SIGNATURE_HEADER,
                Hmac.sign(secret, canonical(method, rawPath, rawQuery, body, user, roleName, timestamp, nonce)));
        return headers;
    }

    /** Xác minh request và claim nonce; cùng một nonce chỉ được chấp nhận một lần trong cửa sổ hợp lệ. */
    public Optional<CurrentUser> verify(String method, String rawPath, String rawQuery, byte[] body,
                                        String userId, String role, String timestamp, String nonce,
                                        String signature) {
        if (isBlank(method) || isBlank(rawPath) || isBlank(userId) || isBlank(role)
                || isBlank(timestamp) || isBlank(nonce) || isBlank(signature)
                || !NONCE_PATTERN.matcher(nonce).matches()) {
            return Optional.empty();
        }

        try {
            long timestampSeconds = Long.parseLong(timestamp);
            Instant signedAt = Instant.ofEpochSecond(timestampSeconds);
            Instant now = clock.instant();
            Duration age = Duration.between(signedAt, now);
            if (age.abs().compareTo(MAX_SKEW) > 0) {
                return Optional.empty();
            }

            UUID parsedUserId = UUID.fromString(userId);
            Role parsedRole = Role.valueOf(role);
            String expected = Hmac.sign(secret,
                    canonical(method, rawPath, rawQuery, body, userId, role, timestamp, nonce));
            if (!Hmac.matches(expected, signature)) {
                return Optional.empty();
            }

            long expiresAtMillis = signedAt.plus(MAX_SKEW).toEpochMilli() + 1L;
            if (!claimNonce(nonce, expiresAtMillis, now.toEpochMilli())) {
                return Optional.empty();
            }
            return Optional.of(new CurrentUser(parsedUserId, parsedRole));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    /** Canonical query là raw query theo RFC 3986, giữ nguyên thứ tự tham số và chuẩn hóa hex escape. */
    public static String canonicalQuery(String rawQuery) {
        return normalizePercentEscapes(rawQuery == null ? "" : rawQuery);
    }

    /** Canonical path tương tự raw path; không decode các ký tự có thể làm thay đổi routing. */
    public static String canonicalPath(String rawPath) {
        return normalizePercentEscapes(rawPath == null ? "" : rawPath);
    }

    private static String canonical(String method, String path, String query, byte[] body, String userId,
                                    String role, String timestamp, String nonce) {
        return String.join("\n", "v2", method.toUpperCase(Locale.ROOT), canonicalPath(path), canonicalQuery(query),
                sha256(body), userId, role, timestamp, nonce);
    }

    private static String sha256(byte[] body) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(body == null ? new byte[0] : body));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 không khả dụng", e);
        }
    }

    private static String newNonce() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    private boolean claimNonce(String nonce, long expiresAtMillis, long nowMillis) {
        if (verificationCount.incrementAndGet() % CLEANUP_INTERVAL == 0
                || usedNonces.size() >= MAX_TRACKED_NONCES) {
            usedNonces.entrySet().removeIf(entry -> entry.getValue() <= nowMillis);
        }
        if (usedNonces.size() >= MAX_TRACKED_NONCES) {
            return false;
        }

        AtomicBoolean claimed = new AtomicBoolean(false);
        usedNonces.compute(nonce, (key, existingExpiry) -> {
            if (existingExpiry == null || existingExpiry <= nowMillis) {
                claimed.set(true);
                return expiresAtMillis;
            }
            return existingExpiry;
        });
        return claimed.get();
    }

    private static String normalizePercentEscapes(String value) {
        StringBuilder normalized = new StringBuilder(value.length());
        for (int index = 0; index < value.length(); index++) {
            char current = value.charAt(index);
            if (current == '%' && index + 2 < value.length()
                    && isHex(value.charAt(index + 1)) && isHex(value.charAt(index + 2))) {
                normalized.append('%')
                        .append(Character.toUpperCase(value.charAt(index + 1)))
                        .append(Character.toUpperCase(value.charAt(index + 2)));
                index += 2;
            } else {
                normalized.append(current);
            }
        }
        return normalized.toString();
    }

    private static boolean isHex(char value) {
        return value >= '0' && value <= '9' || value >= 'a' && value <= 'f' || value >= 'A' && value <= 'F';
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
