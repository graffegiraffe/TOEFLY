package com.toefly.notification.domain.template;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toefly.notification.domain.notification.NotificationChannel;
import com.toefly.notification.domain.notification.NotificationType;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TemplateTest {

    @Test
    @DisplayName("docs/05 §6.13 placeholders are replaced, unknown ones render empty")
    void render() {
        assertThat(TemplateRenderer.render("Week {{weekNo}} is ready{{ missing }}", Map.of("weekNo", "3")))
                .isEqualTo("Week 3 is ready");
        assertThat(TemplateRenderer.render("{{name}} pays $5", Map.of("name", "A$1\\b")))
                .isEqualTo("A$1\\b pays $5");
        assertThat(TemplateRenderer.render(null, Map.of())).isEmpty();
    }

    @Test
    @DisplayName("docs/05 §6.13 a template key is type.channel.language")
    void keys() {
        Template template = new Template(
                NotificationType.WEEK_PUBLISHED, "en", NotificationChannel.EMAIL, "Week {{weekNo}}", "Hi", 0);
        assertThat(template.key()).isEqualTo("WEEK_PUBLISHED.EMAIL.en");
        assertThat(Template.parseKey("WEEK_PUBLISHED.EMAIL.en"))
                .contains(new Template.Key(NotificationType.WEEK_PUBLISHED, NotificationChannel.EMAIL, "en"));
        assertThat(Template.parseKey("WEEK_PUBLISHED.EMAIL")).isEmpty();
        assertThat(Template.parseKey("WEEK_PUBLISHED.FAX.en")).isEmpty();
        assertThat(Template.parseKey("NOPE.EMAIL.en")).isEmpty();
        assertThat(Template.parseKey("WEEK_PUBLISHED.EMAIL.english")).isEmpty();
    }

    @Test
    @DisplayName("docs/05 §6.13 an edit grows the version; an empty or too long text is refused")
    void edit() {
        Template template = new Template(NotificationType.TRIAL_ENDING, "en", NotificationChannel.IN_APP, null, "x", 2);
        assertThat(template.edited("Title", "Body").version()).isEqualTo(3);
        assertThatThrownBy(() -> template.edited(null, " ")).isInstanceOf(InvalidTemplateException.class);
        assertThatThrownBy(() -> template.edited("s".repeat(301), "ok")).isInstanceOf(InvalidTemplateException.class);
        assertThatThrownBy(() -> template.edited(null, "b".repeat(Template.MAX_LENGTH + 1)))
                .isInstanceOf(InvalidTemplateException.class);
    }
}
