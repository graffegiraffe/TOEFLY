package com.toefly.classroom.domain.invitation;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class InvitationCodesTest {

    @Test
    @DisplayName("AC-22.02.1: codes have 8 characters without the ambiguous 0, O, 1 and I")
    void codesAvoidAmbiguousCharacters() {
        Set<String> codes = new HashSet<>();
        Random random = new Random(42);
        for (int i = 0; i < 2000; i++) {
            String code = InvitationCodes.newCode(random);
            assertThat(code).hasSize(8).matches("[A-HJ-NP-Z2-9]{8}");
            codes.add(code);
        }
        assertThat(codes).hasSizeGreaterThan(1990);
    }

    @Test
    @DisplayName("docs/03 §6.12: the link token is 32 random bytes, url-safe, 43 characters")
    void tokens() {
        String token = InvitationCodes.newToken();

        assertThat(token).hasSize(43).matches("[A-Za-z0-9_-]{43}");
        assertThat(InvitationCodes.newToken()).isNotEqualTo(token);
        assertThat(InvitationCodes.parse(token)).contains(new InvitationCodes.Token(token));
    }

    @Test
    @DisplayName("A typed code ignores case, spaces and the dash of K7F2-9QXA")
    void parsesTypedCodes() {
        assertThat(InvitationCodes.parse(" k7f2-9qxa ")).contains(new InvitationCodes.Code("K7F29QXA"));
        assertThat(InvitationCodes.parse("K7F2 9QXA")).contains(new InvitationCodes.Code("K7F29QXA"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "K7F2", "K7F29QXO", "K7F29QX1", "K7F2-9QXA-12", "<script>"})
    @DisplayName("Anything else is not a reference")
    void rejectsJunk(String input) {
        assertThat(InvitationCodes.parse(input)).isEmpty();
    }
}
