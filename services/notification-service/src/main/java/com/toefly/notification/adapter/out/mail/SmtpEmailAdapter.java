package com.toefly.notification.adapter.out.mail;

import com.toefly.notification.application.port.out.DeliveryUnavailableException;
import com.toefly.notification.application.port.out.EmailSenderPort;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;

/**
 * Email over SMTP (docs/12 phase 11b, decision 5): the Brevo SMTP relay in the cluster, Mailpit locally; the provider
 * is configuration only. Every non-transactional message carries RFC 8058 one-click unsubscribe headers.
 */
public class SmtpEmailAdapter implements EmailSenderPort {

    private final JavaMailSender mail;
    private final InternetAddress from;

    public SmtpEmailAdapter(JavaMailSender mail, String from) {
        this.mail = mail;
        try {
            this.from = new InternetAddress(from, true);
        } catch (MessagingException invalid) {
            throw new IllegalArgumentException("toefly.notification.mail.from is not an address: " + from, invalid);
        }
    }

    @Override
    public void send(EmailMessage message) {
        try {
            MimeMessage mime = mail.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(mime, true, StandardCharsets.UTF_8.name());
            helper.setFrom(from);
            helper.setTo(
                    message.toName() == null
                            ? new InternetAddress(message.to())
                            : new InternetAddress(message.to(), message.toName(), StandardCharsets.UTF_8.name()));
            helper.setSubject(message.subject());
            helper.setText(EmailLayout.text(message), EmailLayout.html(message));
            if (message.unsubscribeUrl() != null) {
                mime.setHeader("List-Unsubscribe", "<" + message.unsubscribeUrl() + ">");
                mime.setHeader("List-Unsubscribe-Post", "List-Unsubscribe=One-Click");
            }
            mail.send(mime);
        } catch (MailException | MessagingException | UnsupportedEncodingException failure) {
            throw new DeliveryUnavailableException("SMTP: " + failure.getClass().getSimpleName(), failure);
        }
    }
}
