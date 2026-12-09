package com.toefly.notification.application.port.out;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface DeviceRepository {

    record Device(String token, UUID userId, String platform, String environment, Instant registeredAt) {}

    /** Registers the token for the user; a token moves to the user that registered it last. */
    void save(Device device);

    boolean delete(UUID userId, String token);

    List<Device> devices(UUID userId);

    void deleteByUser(UUID userId);
}
