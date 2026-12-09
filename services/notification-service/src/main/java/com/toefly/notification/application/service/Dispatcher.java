package com.toefly.notification.application.service;

import com.toefly.notification.application.port.out.ContactPort;
import com.toefly.notification.application.port.out.ContactPort.Contact;
import com.toefly.notification.application.port.out.DeliveryUnavailableException;
import com.toefly.notification.application.port.out.DeviceRepository;
import com.toefly.notification.application.port.out.EmailSenderPort;
import com.toefly.notification.application.port.out.LearningRepository;
import com.toefly.notification.application.port.out.NotificationRepository;
import com.toefly.notification.application.port.out.PreferenceRepository;
import com.toefly.notification.application.port.out.PushSenderPort;
import com.toefly.notification.application.port.out.TemplateRepository;
import com.toefly.notification.domain.delivery.PlannedDelivery;
import com.toefly.notification.domain.goal.DayPlan;
import com.toefly.notification.domain.notification.NameRef;
import com.toefly.notification.domain.notification.Notification;
import com.toefly.notification.domain.notification.NotificationChannel;
import com.toefly.notification.domain.notification.NotificationPayload;
import com.toefly.notification.domain.notification.NotificationType;
import com.toefly.notification.domain.preference.NotificationPreference;
import com.toefly.notification.domain.template.Template;
import com.toefly.notification.domain.template.TemplateRenderer;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Delivers due notifications outside the transactions of the listeners (docs/12 phase 11b, decision 4): renders the
 * template, looks up names and the address at profile-service, sends, and retries with backoff on a failure.
 */
@Component
class Dispatcher {

    private static final Logger log = LoggerFactory.getLogger(Dispatcher.class);

    static final String DEFAULT_LANGUAGE = "en";
    static final String DEFAULT_ACTION = "Open in TOEFLY";

    private final NotificationRepository notifications;
    private final PreferenceRepository preferences;
    private final TemplateRepository templates;
    private final DeviceRepository devices;
    private final LearningRepository learning;
    private final ContactPort contacts;
    private final EmailSenderPort email;
    private final PushSenderPort push;
    private final NotificationSettings settings;
    private final Clock clock;

    Dispatcher(
            NotificationRepository notifications,
            PreferenceRepository preferences,
            TemplateRepository templates,
            DeviceRepository devices,
            LearningRepository learning,
            ContactPort contacts,
            EmailSenderPort email,
            PushSenderPort push,
            NotificationSettings settings,
            Clock clock) {
        this.notifications = notifications;
        this.preferences = preferences;
        this.templates = templates;
        this.devices = devices;
        this.learning = learning;
        this.contacts = contacts;
        this.email = email;
        this.push = push;
        this.settings = settings;
        this.clock = clock;
    }

    int dispatchDue() {
        Instant now = clock.instant();
        Contacts lookups = new Contacts(contacts);
        Set<UUID> handled = new HashSet<>();
        for (Notification notification : notifications.lockDue(now, settings.batch())) {
            if (handled.add(notification.id())) {
                deliver(notification, now, lookups).forEach(merged -> handled.add(merged.id()));
            }
        }
        return handled.size();
    }

    /** Delivers one notification; returns the rows it settled (several for a comment summary). */
    List<Notification> deliver(Notification notification, Instant now, Contacts lookups) {
        Optional<String> stop = stopReason(notification);
        if (stop.isPresent()) {
            notifications.update(notification.suppressed(stop.get()));
            return List.of(notification);
        }
        List<Notification> batch = new ArrayList<>(List.of(notification));
        if (notification.type() == NotificationType.COMMENT_ADDED
                && notification.channel().external()) {
            notifications.lockDueComments(notification.userId(), notification.channel(), now).stream()
                    .filter(other -> !other.id().equals(notification.id()))
                    .forEach(batch::add);
        }
        try {
            Map<String, String> params = params(notification.payload(), lookups);
            if (batch.size() > 1 || notification.type() == NotificationType.COMMENT_ADDED) {
                params.put("summary", commentSummary(params, batch.size()));
            }
            Rendered rendered = switch (notification.channel()) {
                case IN_APP -> render(notification.type(), NotificationChannel.IN_APP, DEFAULT_LANGUAGE, params);
                case PUSH -> sendPush(notification, params);
                case EMAIL -> sendEmail(notification, params, lookups);
            };
            if (rendered == null) {
                return batch;
            }
            for (Notification row : batch) {
                notifications.update(row.sent(now, row.payload().rendered(rendered.title(), rendered.body())));
            }
        } catch (DeliveryUnavailableException failure) {
            log.warn(
                    "Delivery of {} {} to {} failed: {}",
                    notification.type(),
                    notification.channel(),
                    notification.userId(),
                    failure.getMessage());
            for (Notification row : batch) {
                notifications.update(row.failedAttempt(now, failure.getMessage()));
            }
        }
        return batch;
    }

    /** Reasons to drop a due notification: the channel was switched off, or the goal of a reminder is met already. */
    private Optional<String> stopReason(Notification notification) {
        if (notification.channel().external() && !notification.type().transactional()) {
            NotificationPreference preference = preferences
                    .find(notification.userId())
                    .orElseGet(() -> NotificationPreference.defaults(notification.userId(), Set.of()));
            if (!preference.enabled(notification.type(), notification.channel())) {
                return Optional.of(PlannedDelivery.PREFERENCE);
            }
        }
        if (notification.type() == NotificationType.DAILY_REMINDER
                || notification.type() == NotificationType.STREAK_SAVER) {
            String day = notification.payload().param("day");
            if (day != null && goalMet(notification.userId(), LocalDate.parse(day))) {
                return Optional.of("GOAL_MET");
            }
        }
        return Optional.empty();
    }

    boolean goalMet(UUID userId, LocalDate day) {
        boolean met = learning.goal(userId).map(goal -> goal.metOn(day)).orElse(false);
        return met || new DayPlan(learning.tasksOn(userId, day)).allDone();
    }

    private @Nullable Rendered sendEmail(Notification notification, Map<String, String> params, Contacts lookups) {
        Optional<Contact> contact = lookups.contact(notification.userId());
        if (contact.isEmpty()) {
            notifications.update(notification.failed("NO_CONTACT"));
            return null;
        }
        Rendered rendered = render(
                notification.type(), NotificationChannel.EMAIL, contact.get().language(), params);
        String unsubscribeUrl = null;
        String unsubscribePage = null;
        if (!notification.type().transactional()) {
            String token = settings.unsubscribe().issue(notification.userId(), notification.type());
            unsubscribeUrl = settings.apiBaseUrl() + "/api/v1/notification-unsubscriptions/" + token;
            unsubscribePage = settings.webBaseUrl() + "/unsubscribe/" + token;
        }
        email.send(new EmailSenderPort.EmailMessage(
                contact.get().email(),
                contact.get().displayName(),
                rendered.title(),
                rendered.body(),
                absolute(notification.payload().link()),
                params.getOrDefault("cta", DEFAULT_ACTION),
                unsubscribeUrl,
                unsubscribePage));
        return rendered;
    }

    private @Nullable Rendered sendPush(Notification notification, Map<String, String> params) {
        List<String> tokens = devices.devices(notification.userId()).stream()
                .map(DeviceRepository.Device::token)
                .toList();
        if (tokens.isEmpty()) {
            notifications.update(notification.suppressed("NO_DEVICE"));
            return null;
        }
        Rendered rendered = render(notification.type(), NotificationChannel.PUSH, DEFAULT_LANGUAGE, params);
        Map<String, String> data = new LinkedHashMap<>();
        data.put("notificationId", notification.id().toString());
        data.put("type", notification.type().name());
        push.send(new PushSenderPort.PushMessage(
                tokens,
                rendered.title(),
                rendered.body(),
                notification.payload().link(),
                notification.type().name(),
                data));
        return rendered;
    }

    /** The template of the language, else English; a push without its own template uses the in-app text. */
    Rendered render(NotificationType type, NotificationChannel channel, String language, Map<String, String> params) {
        Optional<Template> template =
                templates.find(type, channel, language).or(() -> templates.find(type, channel, DEFAULT_LANGUAGE));
        if (template.isEmpty() && channel != NotificationChannel.IN_APP) {
            template = templates.find(type, NotificationChannel.IN_APP, DEFAULT_LANGUAGE);
        }
        if (template.isEmpty()) {
            return new Rendered(type.name(), "");
        }
        return new Rendered(
                TemplateRenderer.render(template.get().subject(), params),
                TemplateRenderer.render(template.get().body(), params));
    }

    /** Template parameters with the names of other users looked up. */
    static Map<String, String> params(NotificationPayload payload, Contacts lookups) {
        Map<String, String> params = new HashMap<>(payload.params());
        payload.names().forEach((name, ref) -> params.put(name, ref.render(lookups.name(ref))));
        return params;
    }

    static String commentSummary(Map<String, String> params, int count) {
        String author = params.getOrDefault("authorName", "Your tutor");
        if (count <= 1) {
            return author + " commented on " + params.getOrDefault("targetName", "a task");
        }
        return count + " new comments, the latest from " + author;
    }

    @Nullable
    String absolute(@Nullable String link) {
        if (link == null || link.startsWith("http://") || link.startsWith("https://")) {
            return link;
        }
        return settings.webBaseUrl() + link;
    }

    record Rendered(String title, String body) {}

    /** Contacts of one dispatcher run: a name lookup that fails falls back to the generic name. */
    static final class Contacts {

        private final ContactPort port;
        private final Map<UUID, Optional<Contact>> cache = new HashMap<>();

        Contacts(ContactPort port) {
            this.port = port;
        }

        Optional<Contact> contact(UUID userId) {
            Optional<Contact> known = cache.get(userId);
            if (known != null) {
                return known;
            }
            Optional<Contact> contact = port.contact(userId);
            cache.put(userId, contact);
            return contact;
        }

        @Nullable
        String name(NameRef ref) {
            try {
                return contact(ref.userId()).map(Contact::displayName).orElse(null);
            } catch (DeliveryUnavailableException unavailable) {
                return null;
            }
        }
    }
}
