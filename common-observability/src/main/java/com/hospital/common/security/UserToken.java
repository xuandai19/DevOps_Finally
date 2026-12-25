package com.hospital.common.security;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Token người dùng mô phỏng, ký HMAC (không phải JWT): {@code hm1.<userId>.<ROLE>.<expEpochSeconds>.<chữ ký>}.
 * Token được cấp ngoài hệ thống (deploy/issue-token.sh) bởi người giữ secret; chỉ gateway xác minh.
 */
public record UserToken(UUID userId, Role role, Instant expiresAt) {

    private static final String VERSION = "hm1";
    private static final Duration MAX_LIFETIME = Duration.ofHours(24);

    public static String issue(String secret, UUID userId, Role role, Instant expiresAt) {
        String payload = VERSION + "." + userId + "." + role.name() + "." + expiresAt.getEpochSecond();
        return payload + "." + Hmac.sign(secret, payload);
    }

    /** Rỗng nếu sai định dạng, sai chữ ký, hết hạn, sống quá 24h hoặc mang vai trò SERVICE. */
    public static Optional<UserToken> verify(String secret, String token, Instant now) {
        if (token == null || token.length() > 256) {
            return Optional.empty();
        }
        String[] parts = token.split("\\.", -1);
        if (parts.length != 5 || !VERSION.equals(parts[0])) {
            return Optional.empty();
        }
        String payload = token.substring(0, token.lastIndexOf('.'));
        if (!Hmac.matches(Hmac.sign(secret, payload), parts[4])) {
            return Optional.empty();
        }
        try {
            UUID userId = UUID.fromString(parts[1]);
            Role role = Role.valueOf(parts[2]);
            Instant expiresAt = Instant.ofEpochSecond(Long.parseLong(parts[3]));
            if (role == Role.SERVICE || !expiresAt.isAfter(now) || expiresAt.isAfter(now.plus(MAX_LIFETIME))) {
                return Optional.empty();
            }
            return Optional.of(new UserToken(userId, role, expiresAt));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }
}
