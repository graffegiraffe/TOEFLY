package com.toefly.notification.adapter.in.web;

import com.toefly.notification.adapter.in.web.api.DevicesApi;
import com.toefly.notification.adapter.in.web.dto.Device;
import com.toefly.notification.adapter.in.web.dto.RegisterDeviceRequest;
import com.toefly.notification.application.port.in.DeviceUseCase;
import java.time.ZoneOffset;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;

/** APNs tokens of iOS devices (docs/05 §6.13); the iOS app registers them in phase 12e. */
@RestController
public class DeviceController implements DevicesApi {

    private final DeviceUseCase devices;
    private final CurrentUser currentUser;

    public DeviceController(DeviceUseCase devices, CurrentUser currentUser) {
        this.devices = devices;
        this.currentUser = currentUser;
    }

    @Override
    @PreAuthorize("hasAnyRole('STUDENT', 'TUTOR')")
    public ResponseEntity<Device> registerDevice(RegisterDeviceRequest request) {
        var device = devices.register(
                currentUser.get().userId(),
                request.getToken(),
                request.getPlatform().getValue(),
                request.getEnvironment().getValue());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new Device()
                        .token(device.token())
                        .platform(Device.PlatformEnum.fromValue(device.platform()))
                        .environment(Device.EnvironmentEnum.fromValue(device.environment()))
                        .registeredAt(device.registeredAt().atOffset(ZoneOffset.UTC)));
    }

    @Override
    @PreAuthorize("hasAnyRole('STUDENT', 'TUTOR')")
    public ResponseEntity<Void> deleteDevice(String deviceToken) {
        devices.remove(currentUser.get().userId(), deviceToken);
        return ResponseEntity.noContent().build();
    }
}
