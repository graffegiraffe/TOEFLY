package com.toefly.profile.application.port.in;

import com.toefly.profile.domain.profile.ExplanationLanguage;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** The address of a user for notification-service, read at every send (docs/05 §9.3.10). */
public interface GetUserContactUseCase {

    Optional<UserContact> contact(UUID userId);

    record UserContact(UUID userId, String email, @Nullable String displayName, ExplanationLanguage language) {}
}
