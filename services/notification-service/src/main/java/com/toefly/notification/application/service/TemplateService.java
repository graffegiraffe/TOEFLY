package com.toefly.notification.application.service;

import com.toefly.notification.application.port.in.NotFoundException;
import com.toefly.notification.application.port.in.TemplateUseCase;
import com.toefly.notification.application.port.in.VersionMismatchException;
import com.toefly.notification.application.port.out.TemplateRepository;
import com.toefly.notification.domain.template.Template;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Admin edits of the texts (docs/05 §6.13); the dispatcher reads the template at every delivery. */
@Service
public class TemplateService implements TemplateUseCase {

    private final TemplateRepository templates;

    public TemplateService(TemplateRepository templates) {
        this.templates = templates;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Template> list() {
        return templates.all();
    }

    @Override
    @Transactional
    public Template update(String key, @Nullable String subject, String body, @Nullable Integer expectedVersion) {
        Template.Key parsed = Template.parseKey(key).orElseThrow(() -> new NotFoundException("NotificationTemplate"));
        var stored = templates.find(parsed.type(), parsed.channel(), parsed.language());
        if (stored.isPresent() && (expectedVersion == null || stored.get().version() != expectedVersion)) {
            throw new VersionMismatchException();
        }
        Template current =
                stored.orElseGet(() -> new Template(parsed.type(), parsed.language(), parsed.channel(), null, " ", -1));
        Template next = current.edited(subject, body);
        if (!templates.save(next, current.version())) {
            throw new VersionMismatchException();
        }
        return next;
    }
}
