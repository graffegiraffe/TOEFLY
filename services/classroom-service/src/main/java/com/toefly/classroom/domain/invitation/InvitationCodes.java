package com.toefly.classroom.domain.invitation;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.Locale;
import java.util.Optional;
import java.util.random.RandomGenerator;

/**
 * Codes and link tokens of invitations (AC-22.02.1, docs/03 §6.12): an 8-character code over an alphabet without
 * {@code 0/O/1/I}, and a 32-byte url-safe token of the link {@code /join/<token>}.
 */
public final class InvitationCodes {

    public static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    public static final int CODE_LENGTH = 8;
    public static final int TOKEN_LENGTH = 43;

    private static final RandomGenerator RANDOM = new SecureRandom();

    private InvitationCodes() {}

    public static String newCode() {
        return newCode(RANDOM);
    }

    static String newCode(RandomGenerator random) {
        StringBuilder code = new StringBuilder(CODE_LENGTH);
        for (int i = 0; i < CODE_LENGTH; i++) {
            code.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return code.toString();
    }

    public static String newToken() {
        byte[] bytes = new byte[32];
        ((SecureRandom) RANDOM).nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** What a learner typed or followed: a code (case, spaces and dashes ignored) or a link token. */
    public sealed interface Reference permits Code, Token {}

    public record Code(String value) implements Reference {}

    public record Token(String value) implements Reference {}

    public static Optional<Reference> parse(String input) {
        String trimmed = input.strip();
        if (trimmed.length() == TOKEN_LENGTH && trimmed.chars().allMatch(InvitationCodes::urlSafe)) {
            return Optional.of(new Token(trimmed));
        }
        String code = trimmed.replace("-", "").replace(" ", "").toUpperCase(Locale.ROOT);
        if (code.length() == CODE_LENGTH && code.chars().allMatch(c -> ALPHABET.indexOf(c) >= 0)) {
            return Optional.of(new Code(code));
        }
        return Optional.empty();
    }

    private static boolean urlSafe(int c) {
        return (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '-' || c == '_';
    }
}
