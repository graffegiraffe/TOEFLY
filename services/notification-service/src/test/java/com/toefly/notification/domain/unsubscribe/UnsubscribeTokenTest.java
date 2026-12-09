package com.toefly.notification.domain.unsubscribe;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toefly.notification.domain.notification.NotificationType;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class UnsubscribeTokenTest {

    final UnsubscribeToken tokens = new UnsubscribeToken("a-secret-of-the-test-only");

    @Test
    @DisplayName("AC-19.07.4 the token names the user and the type and survives a round trip")
    void roundTrip() {
        UUID user = UUID.randomUUID();
        String token = tokens.issue(user, NotificationType.WEEK_PUBLISHED);
        assertThat(token).matches("[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+");
        assertThat(tokens.verify(token)).contains(new UnsubscribeToken.Subject(user, NotificationType.WEEK_PUBLISHED));
    }

    @Test
    @DisplayName("AC-19.07.4 a forged or malformed token is refused")
    void forged() {
        String token = tokens.issue(UUID.randomUUID(), NotificationType.WEEK_PUBLISHED);
        String otherType = new UnsubscribeToken("another-secret-entirely")
                .issue(UUID.randomUUID(), NotificationType.WEEK_PUBLISHED);
        assertThat(tokens.verify(otherType)).isEmpty();
        assertThat(tokens.verify(token.substring(0, token.indexOf('.')) + ".AAAA"))
                .isEmpty();
        assertThat(tokens.verify("no-dot")).isEmpty();
        assertThat(tokens.verify(".x")).isEmpty();
        assertThat(tokens.verify("x.")).isEmpty();
        assertThat(tokens.verify("%%%.%%%")).isEmpty();
        assertThatThrownBy(() -> new UnsubscribeToken("short")).isInstanceOf(IllegalArgumentException.class);
    }
}
