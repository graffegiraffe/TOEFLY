package com.toefly.notification.application.port.in;

import com.toefly.notification.domain.notification.NotificationType;
import java.util.Optional;

/** One-click unsubscribe without signing in (INV-NTF-05, AC-19.07.4). */
public interface UnsubscribeUseCase {

    record Unsubscription(NotificationType type, boolean unsubscribed) {}

    /** What the link cancels; empty for a forged token. */
    Optional<Unsubscription> inspect(String token);

    /** Switches the emails of the type off; empty for a forged token. */
    Optional<Unsubscription> unsubscribe(String token);
}
