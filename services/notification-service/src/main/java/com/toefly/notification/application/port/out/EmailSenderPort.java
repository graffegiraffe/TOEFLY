package com.toefly.notification.application.port.out;

import org.jspecify.annotations.Nullable;

/** Sends one email: Brevo over SMTP in the cluster, Mailpit locally (docs/12 phase 11b, decision 5). */
public interface EmailSenderPort {

    /**
     * @param body plain text, paragraphs separated by blank lines
     * @param actionUrl absolute link of the button, if any
     * @param unsubscribeUrl one-click unsubscribe (RFC 8058), absent for transactional mail
     */
    record EmailMessage(
            String to,
            @Nullable String toName,
            String subject,
            String body,
            @Nullable String actionUrl,
            String actionLabel,
            @Nullable String unsubscribeUrl,
            @Nullable String unsubscribePage) {}

    /** @throws DeliveryUnavailableException when the server does not take the message */
    void send(EmailMessage message);
}
