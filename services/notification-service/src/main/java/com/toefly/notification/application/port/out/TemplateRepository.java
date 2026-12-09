package com.toefly.notification.application.port.out;

import com.toefly.notification.domain.notification.NotificationChannel;
import com.toefly.notification.domain.notification.NotificationType;
import com.toefly.notification.domain.template.Template;
import java.util.List;
import java.util.Optional;

public interface TemplateRepository {

    Optional<Template> find(NotificationType type, NotificationChannel channel, String language);

    List<Template> all();

    /** Saves if the stored version is still {@code expectedVersion} (or the template is new and it is -1). */
    boolean save(Template template, int expectedVersion);
}
