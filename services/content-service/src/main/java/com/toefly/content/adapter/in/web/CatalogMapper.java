package com.toefly.content.adapter.in.web;

import com.toefly.content.adapter.in.web.dto.AdminItemSetRow;
import com.toefly.content.adapter.in.web.dto.ExamFormat;
import com.toefly.content.adapter.in.web.dto.ItemSet;
import com.toefly.content.adapter.in.web.dto.ItemSetSummary;
import com.toefly.content.adapter.in.web.dto.ItemStatus;
import com.toefly.content.adapter.in.web.dto.Provenance;
import com.toefly.content.adapter.in.web.dto.Section;
import com.toefly.content.adapter.in.web.dto.SourceRef;
import com.toefly.content.adapter.in.web.dto.TaskType;
import com.toefly.content.application.port.in.BrowseCatalogUseCase.ItemRef;
import com.toefly.content.application.port.in.BrowseCatalogUseCase.Row;
import com.toefly.content.domain.catalog.Source;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

final class CatalogMapper {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private CatalogMapper() {}

    static SourceRef source(Source s) {
        return new SourceRef()
                .code(s.code())
                .title(s.title())
                .publisher(s.publisher())
                .year(s.year())
                .url(s.url())
                .attribution(s.attributionText())
                .legacy(s.legacy());
    }

    static ItemSetSummary summary(Row row) {
        var s = row.itemSet();
        return new ItemSetSummary()
                .id(s.id())
                .version(s.version())
                .taskType(TaskType.fromValue(s.taskType().name()))
                .section(
                        s.section() == null
                                ? null
                                : Section.fromValue(s.section().name()))
                .examFormat(ExamFormat.fromValue(s.examFormat().name()))
                .cefr(s.cefr())
                .topic(s.topic())
                .itemCount(s.itemCount())
                .estimatedMinutes(BigDecimal.valueOf(s.estimatedMinutes()))
                .source(source(row.source()));
    }

    static AdminItemSetRow adminRow(Row row) {
        var s = row.itemSet();
        return new AdminItemSetRow()
                .id(s.id())
                .version(s.version())
                .taskType(TaskType.fromValue(s.taskType().name()))
                .examFormat(ExamFormat.fromValue(s.examFormat().name()))
                .cefr(s.cefr())
                .topic(s.topic())
                .status(ItemStatus.fromValue(s.status().name()))
                .hiddenReason(s.hiddenReason() == null ? null : s.hiddenReason().name())
                .provenance(Provenance.fromValue(s.provenance().name()))
                .sourceCode(row.source().code())
                .itemCount(s.itemCount())
                .openReports(row.openReports());
    }

    static com.toefly.content.adapter.in.web.dto.@org.jspecify.annotations.Nullable Extraction extraction(
            com.toefly.content.application.seed.@org.jspecify.annotations.Nullable Extraction e) {
        if (e == null) {
            return null;
        }
        return new com.toefly.content.adapter.in.web.dto.Extraction()
                .method(com.toefly.content.adapter.in.web.dto.Extraction.MethodEnum.fromValue(e.method()))
                .reviewed(e.reviewed())
                .warnings(e.warnings());
    }

    /** The title of the stimulus of a payload, else the fallback (the topic of the set). */
    /** A stored payload as a JSON object for the DTOs. */
    static Map<String, Object> payload(String payload) {
        return JSON.convertValue(JSON.readTree(payload), new TypeReference<Map<String, Object>>() {});
    }

    static String stimulusTitle(String payload, String fallback) {
        JsonNode title = JSON.readTree(payload).path("stimulus").path("title");
        return title.isString() && !title.asString().isBlank() ? title.asString() : fallback;
    }

    /** {@code summary} of a rule card, else its {@code title}; null without a card. */
    static @org.jspecify.annotations.Nullable String ruleSummary(
            @org.jspecify.annotations.Nullable String ruleCardJson) {
        if (ruleCardJson == null) {
            return null;
        }
        JsonNode card = JSON.readTree(ruleCardJson);
        for (String field : new String[] {"summary", "title"}) {
            if (card.path(field).isString() && !card.path(field).asString().isBlank()) {
                return card.path(field).asString();
            }
        }
        return null;
    }

    static ItemSet full(
            com.toefly.content.domain.catalog.ItemSet s, Source source, boolean withKeys, List<ItemRef> items) {
        JsonNode payload = JSON.readTree(s.payload());
        stampItemIds(payload, items);
        Map<String, Object> body = JSON.convertValue(
                withKeys ? payload : PayloadRedactor.redact(payload), new TypeReference<Map<String, Object>>() {});
        return new ItemSet()
                .id(s.id())
                .version(s.version())
                .taskType(TaskType.fromValue(s.taskType().name()))
                .section(
                        s.section() == null
                                ? null
                                : Section.fromValue(s.section().name()))
                .examFormat(ExamFormat.fromValue(s.examFormat().name()))
                .cefr(s.cefr())
                .topic(s.topic())
                .skills(s.skills())
                .itemCount(s.itemCount())
                .estimatedMinutes(BigDecimal.valueOf(s.estimatedMinutes()))
                .etsNormSeconds(s.etsNormSeconds())
                .status(ItemStatus.fromValue(s.status().name()))
                .source(source(source))
                .payload(body)
                .provenance(com.toefly.content.adapter.in.web.dto.Provenance.fromValue(
                        s.provenance().name()));
    }

    /** Puts the content {@code item.id} on each payload item so callers can address it by UUID. */
    private static void stampItemIds(JsonNode payload, List<ItemRef> items) {
        if (!(payload instanceof ObjectNode root)
                || !(root.path("items") instanceof ArrayNode arr)
                || items.isEmpty()) {
            return;
        }
        Map<Integer, UUID> byOrdinal = new HashMap<>();
        for (ItemRef item : items) {
            byOrdinal.put(item.ordinal(), item.id());
        }
        for (JsonNode node : arr) {
            if (node instanceof ObjectNode item) {
                UUID id = byOrdinal.get(item.path("ordinal").asInt());
                if (id != null) {
                    item.put("itemId", id.toString());
                }
            }
        }
    }
}
