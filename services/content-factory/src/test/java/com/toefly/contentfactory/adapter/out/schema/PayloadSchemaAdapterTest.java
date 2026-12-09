package com.toefly.contentfactory.adapter.out.schema;

import static org.assertj.core.api.Assertions.assertThat;

import com.toefly.contentfactory.Drafts;
import com.toefly.contentfactory.domain.draft.PayloadAssembler;
import com.toefly.contentfactory.domain.draft.Tree;
import com.toefly.contentfactory.domain.task.TaskType;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class PayloadSchemaAdapterTest {

    static final PayloadSchemaAdapter SCHEMAS = new PayloadSchemaAdapter();

    @ParameterizedTest
    @EnumSource(TaskType.class)
    void assembledPayloadsMatchTheSeedSchemas(TaskType type) {
        for (long seed : new long[] {1, 42, 9_999}) {
            var set = PayloadAssembler.assemble(type, Drafts.of(type), seed);
            assertThat(SCHEMAS.violations(type, set.payload()))
                    .as(type + " seed " + seed)
                    .isEmpty();
        }
    }

    @Test
    void reportsMissingAndUnexpectedFields() {
        var payload =
                Drafts.copy(PayloadAssembler.assemble(TaskType.READ_DAILY_LIFE, Drafts.of(TaskType.READ_DAILY_LIFE), 3)
                        .payload());
        Map<String, Object> item = Tree.maps(payload, "items").getFirst();
        item.remove("answerKey");
        item.put("hint", "free answer");

        List<String> violations = SCHEMAS.violations(TaskType.READ_DAILY_LIFE, payload);

        assertThat(violations)
                .anyMatch(v -> v.contains("missing required property answerKey"))
                .anyMatch(v -> v.contains("unexpected property hint"));
    }

    @Test
    void checksConstAndBounds() {
        var payload = Drafts.copy(PayloadAssembler.assemble(TaskType.WRITE_EMAIL, Drafts.of(TaskType.WRITE_EMAIL), 3)
                .payload());
        Tree.map(payload, "stimulus").put("timeLimitSeconds", 300);

        assertThat(SCHEMAS.violations(TaskType.WRITE_EMAIL, payload)).anyMatch(v -> v.contains("must be 420"));
    }
}
