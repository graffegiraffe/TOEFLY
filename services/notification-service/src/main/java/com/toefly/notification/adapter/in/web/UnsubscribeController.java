package com.toefly.notification.adapter.in.web;

import com.toefly.notification.adapter.in.web.api.UnsubscribeApi;
import com.toefly.notification.adapter.in.web.dto.NotificationType;
import com.toefly.notification.adapter.in.web.dto.Unsubscription;
import com.toefly.notification.application.port.in.NotFoundException;
import com.toefly.notification.application.port.in.UnsubscribeUseCase;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/** One-click unsubscribe without signing in (AC-19.07.4, RFC 8058); the signed token is the credential. */
@RestController
public class UnsubscribeController implements UnsubscribeApi {

    private final UnsubscribeUseCase unsubscribe;

    public UnsubscribeController(UnsubscribeUseCase unsubscribe) {
        this.unsubscribe = unsubscribe;
    }

    @Override
    public ResponseEntity<Unsubscription> getUnsubscription(String token) {
        return ResponseEntity.ok(
                dto(unsubscribe.inspect(token).orElseThrow(() -> new NotFoundException("Unsubscription"))));
    }

    @Override
    public ResponseEntity<Unsubscription> unsubscribe(String token) {
        return ResponseEntity.ok(
                dto(unsubscribe.unsubscribe(token).orElseThrow(() -> new NotFoundException("Unsubscription"))));
    }

    private static Unsubscription dto(UnsubscribeUseCase.Unsubscription result) {
        return new Unsubscription()
                .type(NotificationType.fromValue(result.type().name()))
                .unsubscribed(result.unsubscribed());
    }
}
