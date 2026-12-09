package com.toefly.notification.application.port.in;

import com.toefly.notification.domain.template.Template;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** Admin: texts of emails, pushes and in-app notifications (docs/05 §6.13). */
public interface TemplateUseCase {

    List<Template> list();

    /**
     * Edits or adds the template of a key {@code <type>.<channel>.<language>}.
     *
     * @param expectedVersion the {@code If-Match} version; {@code null} only creates a new template
     * @throws NotFoundException for a malformed key
     * @throws VersionMismatchException when the version is stale or the template exists without {@code If-Match}
     */
    Template update(String key, @Nullable String subject, String body, @Nullable Integer expectedVersion);
}
