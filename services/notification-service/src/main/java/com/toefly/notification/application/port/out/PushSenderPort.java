package com.toefly.notification.application.port.out;

import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** Sends a push to the devices of a user (APNs; locally `.apns` files, docs/12 phase 11b, decision 6). */
public interface PushSenderPort {

    record PushMessage(
            List<String> deviceTokens,
            String title,
            String body,
            @Nullable String deepLink,
            String category,
            Map<String, String> data) {}

    /** @throws DeliveryUnavailableException when the push service does not take the message */
    void send(PushMessage message);
}
