package com.toefly.notification.application.service;

import com.toefly.notification.application.port.in.DeviceUseCase;
import com.toefly.notification.application.port.in.NotFoundException;
import com.toefly.notification.application.port.out.DeviceRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** APNs tokens of iOS devices (docs/05 §6.13); the token itself is the key. */
@Service
public class DeviceService implements DeviceUseCase {

    private final DeviceRepository devices;
    private final Clock clock;

    public DeviceService(DeviceRepository devices, Clock clock) {
        this.devices = devices;
        this.clock = clock;
    }

    @Override
    @Transactional
    public RegisteredDevice register(UUID userId, String token, String platform, String environment) {
        Instant now = clock.instant();
        devices.save(new DeviceRepository.Device(token, userId, platform, environment, now));
        return new RegisteredDevice(token, platform, environment, now);
    }

    @Override
    @Transactional
    public void remove(UUID userId, String token) {
        if (!devices.delete(userId, token)) {
            throw new NotFoundException("Device");
        }
    }
}
