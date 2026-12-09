package com.toefly.notification.domain.unsubscribe;

import com.toefly.notification.domain.notification.NotificationType;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * One-click unsubscribe token (INV-NTF-05, docs/05 §6.13): {@code base64url(userId:type).base64url(HMAC-SHA256)}. It
 * does not expire, because RFC 8058 links must work without signing in.
 */
public final class UnsubscribeToken {

    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DECODER = Base64.getUrlDecoder();

    private final byte[] secret;

    public UnsubscribeToken(String secret) {
        if (secret.length() < 16) {
            throw new IllegalArgumentException("The unsubscribe secret needs at least 16 characters");
        }
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
    }

    public record Subject(UUID userId, NotificationType type) {}

    public String issue(UUID userId, NotificationType type) {
        byte[] body = (userId + ":" + type.name()).getBytes(StandardCharsets.UTF_8);
        return ENCODER.encodeToString(body) + "." + ENCODER.encodeToString(sign(body));
    }

    public Optional<Subject> verify(String token) {
        int dot = token.indexOf('.');
        if (dot <= 0 || dot == token.length() - 1) {
            return Optional.empty();
        }
        try {
            byte[] body = DECODER.decode(token.substring(0, dot));
            byte[] signature = DECODER.decode(token.substring(dot + 1));
            if (!MessageDigest.isEqual(sign(body), signature)) {
                return Optional.empty();
            }
            String[] parts = new String(body, StandardCharsets.UTF_8).split(":", 2);
            if (parts.length != 2) {
                return Optional.empty();
            }
            return NotificationType.parse(parts[1]).map(type -> new Subject(UUID.fromString(parts[0]), type));
        } catch (IllegalArgumentException malformed) {
            return Optional.empty();
        }
    }

    private byte[] sign(byte[] body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return mac.doFinal(body);
        } catch (GeneralSecurityException impossible) {
            throw new IllegalStateException("HmacSHA256 is not available", impossible);
        }
    }
}
