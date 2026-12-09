package com.toefly.notification.application.port.in;

import java.time.Instant;
import java.util.UUID;

/** iOS devices for push (docs/05 §6.13). */
public interface DeviceUseCase {

    record RegisteredDevice(String token, String platform, String environment, Instant registeredAt) {}

    RegisteredDevice register(UUID userId, String token, String platform, String environment);

    /** @throws NotFoundException when the user has no such token */
    void remove(UUID userId, String token);
}
