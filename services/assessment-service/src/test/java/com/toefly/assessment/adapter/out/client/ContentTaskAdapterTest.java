package com.toefly.assessment.adapter.out.client;

import static org.assertj.core.api.Assertions.assertThat;

import com.toefly.assessment.application.port.out.TaskContent;
import com.toefly.assessment.domain.submission.TaskType;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

@DisplayName("ContentTaskAdapter maps Writing and Speaking item sets")
class ContentTaskAdapterTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    @DisplayName("Listen and Repeat loads stamped itemIds, ordinals and reference texts")
    void listenAndRepeat() {
        UUID setId = UUID.fromString("11111111-1111-4111-8111-111111111111");
        UUID item1 = UUID.fromString("22222222-2222-4222-8222-222222222222");
        UUID item2 = UUID.fromString("33333333-3333-4333-8333-333333333333");
        TaskContent task = ContentTaskAdapter.task(setId, JSON.readTree("""
                        {
                          "id": "%s",
                          "version": 2,
                          "taskType": "LISTEN_AND_REPEAT",
                          "status": "PUBLISHED",
                          "payload": {
                            "stimulus": { "scenario": "At the cafe" },
                            "items": [
                              { "ordinal": 2, "itemId": "%s", "text": "Second line." },
                              { "ordinal": 1, "itemId": "%s", "text": "First line." }
                            ]
                          }
                        }
                        """.formatted(setId, item2, item1)));
        assertThat(task.taskType()).isEqualTo(TaskType.LISTEN_AND_REPEAT);
        assertThat(task.itemSetVersion()).isEqualTo(2);
        assertThat(task.promptText()).isEqualTo("At the cafe");
        assertThat(task.model()).isNull();
        assertThat(task.items()).extracting(TaskContent.Item::itemId).containsExactly(item1, item2);
        assertThat(task.items()).extracting(TaskContent.Item::text).containsExactly("First line.", "Second line.");
        assertThat(task.referenceTexts(java.util.List.of(item2, item1))).containsExactly("Second line.", "First line.");
    }

    @Test
    @DisplayName("Interview loads question text and optional model answer per item")
    void interview() {
        UUID setId = UUID.fromString("44444444-4444-4444-8444-444444444444");
        UUID item = UUID.fromString("55555555-5555-4555-8555-555555555555");
        TaskContent task = ContentTaskAdapter.task(setId, JSON.readTree("""
                        {
                          "id": "%s",
                          "version": 1,
                          "taskType": "TAKE_AN_INTERVIEW",
                          "status": "APPROVED",
                          "payload": {
                            "stimulus": { "scenario": "Campus" },
                            "items": [
                              {
                                "ordinal": 1,
                                "itemId": "%s",
                                "text": "What do you study?",
                                "modelAnswer": { "text": "I study biology.", "source": "BOOK" }
                              }
                            ]
                          }
                        }
                        """.formatted(setId, item)));
        assertThat(task.taskType()).isEqualTo(TaskType.TAKE_AN_INTERVIEW);
        assertThat(task.items()).hasSize(1);
        assertThat(task.items().getFirst().text()).isEqualTo("What do you study?");
        assertThat(task.items().getFirst().modelAnswer()).isEqualTo("I study biology.");
        assertThat(task.referenceTexts(java.util.List.of(item))).isEmpty();
        assertThat(task.model()).isNull();
    }
}
