package com.toefly.notification.adapter.out.push;

import com.toefly.notification.application.port.out.DeliveryUnavailableException;
import com.toefly.notification.application.port.out.PushSenderPort;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import tools.jackson.databind.json.JsonMapper;

/**
 * Demo mode of push (docs/12 phase 11b, decision 6): without an APNs key ({@code .p8}) every push becomes an
 * {@code .apns} file in the format of {@code xcrun simctl push <device> <file>}, so a simulator on a Mac can show it.
 * The APNs HTTP/2 adapter replaces this bean once the Apple Developer account exists (phases 12e, 13).
 */
public class ApnsFileAdapter implements PushSenderPort {

    static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private final Path directory;
    private final String bundleId;
    private final JsonMapper json;
    private final Clock clock;

    public ApnsFileAdapter(Path directory, String bundleId, JsonMapper json, Clock clock) {
        this.directory = directory;
        this.bundleId = bundleId;
        this.json = json;
        this.clock = clock;
    }

    @Override
    public void send(PushMessage message) {
        Map<String, Object> alert = new LinkedHashMap<>();
        alert.put("title", message.title());
        alert.put("body", message.body());
        Map<String, Object> aps = new LinkedHashMap<>();
        aps.put("alert", alert);
        aps.put("sound", "default");
        aps.put("category", message.category());
        aps.put("thread-id", message.category());
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("Simulator Target Bundle", bundleId);
        payload.put("aps", aps);
        if (message.deepLink() != null) {
            payload.put("deepLink", message.deepLink());
        }
        payload.putAll(message.data());
        payload.put("deviceTokens", message.deviceTokens());
        String name = STAMP.format(clock.instant().atZone(java.time.ZoneOffset.UTC)) + "-" + message.category() + "-"
                + UUID.randomUUID().toString().substring(0, 8) + ".apns";
        try {
            Files.createDirectories(directory);
            Files.writeString(directory.resolve(name), json.writeValueAsString(payload), StandardCharsets.UTF_8);
        } catch (IOException failure) {
            throw new DeliveryUnavailableException("APNs file: " + failure.getMessage(), failure);
        }
    }
}
