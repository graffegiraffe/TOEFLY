package com.toefly.profile.adapter.in.web;

import com.toefly.profile.adapter.in.web.api.InternalApi;
import com.toefly.profile.adapter.in.web.dto.ExplanationLanguage;
import com.toefly.profile.adapter.in.web.dto.UserContact;
import com.toefly.profile.application.port.in.GetUserContactUseCase;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/** Service-to-service operations under {@code /internal/v1} (scope {@code internal}, docs/05 §9.3.10). */
@RestController
public class InternalController implements InternalApi {

    private final GetUserContactUseCase contacts;

    public InternalController(GetUserContactUseCase contacts) {
        this.contacts = contacts;
    }

    @Override
    public ResponseEntity<UserContact> getUserContact(UUID userId) {
        var contact = contacts.contact(userId).orElseThrow(() -> new ResourceNotFoundException("UserContact"));
        return ResponseEntity.ok(new UserContact()
                .userId(contact.userId())
                .email(contact.email())
                .displayName(contact.displayName())
                .explanationLanguage(
                        ExplanationLanguage.fromValue(contact.language().code())));
    }
}
