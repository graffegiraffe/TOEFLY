package com.toefly.notification.adapter.in.web;

import com.toefly.notification.adapter.in.web.api.TemplatesApi;
import com.toefly.notification.adapter.in.web.dto.NotificationChannel;
import com.toefly.notification.adapter.in.web.dto.NotificationTemplate;
import com.toefly.notification.adapter.in.web.dto.NotificationTemplateRequest;
import com.toefly.notification.adapter.in.web.dto.NotificationType;
import com.toefly.notification.adapter.in.web.dto.TemplateList;
import com.toefly.notification.application.port.in.TemplateUseCase;
import com.toefly.notification.domain.template.Template;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;

/** Admin: texts of the notifications (docs/05 §6.13). */
@RestController
public class TemplateController implements TemplatesApi {

    private final TemplateUseCase templates;

    public TemplateController(TemplateUseCase templates) {
        this.templates = templates;
    }

    @Override
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<TemplateList> listNotificationTemplates() {
        return ResponseEntity.ok(new TemplateList()
                .items(templates.list().stream().map(TemplateController::dto).toList()));
    }

    @Override
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<NotificationTemplate> putNotificationTemplate(
            String templateKey, NotificationTemplateRequest request, @Nullable String ifMatch) {
        Template saved = templates.update(templateKey, request.getSubject(), request.getBody(), ETags.version(ifMatch));
        return ResponseEntity.ok().eTag(ETags.of(saved.version())).body(dto(saved));
    }

    static NotificationTemplate dto(Template template) {
        return new NotificationTemplate()
                .templateKey(template.key())
                .type(NotificationType.fromValue(template.type().name()))
                .channel(NotificationChannel.fromValue(template.channel().name()))
                .language(template.language())
                .subject(template.subject())
                .body(template.body())
                .version(template.version());
    }
}
