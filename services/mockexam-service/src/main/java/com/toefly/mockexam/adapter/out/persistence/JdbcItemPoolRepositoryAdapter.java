package com.toefly.mockexam.adapter.out.persistence;

import com.toefly.mockexam.application.port.out.ItemPoolRepository;
import com.toefly.mockexam.domain.exam.TaskType;
import com.toefly.mockexam.domain.form.PoolItem;
import com.toefly.mockexam.domain.form.PoolSet;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@Component
public class JdbcItemPoolRepositoryAdapter implements ItemPoolRepository {

    private static final TypeReference<List<PoolItem>> ITEMS = new TypeReference<>() {};

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public JdbcItemPoolRepositoryAdapter(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public void publish(PoolSet set, @Nullable String cefr) {
        jdbc.sql("""
                        INSERT INTO item_pool (item_set_id, version, task_type, cefr, b_mean, item_count,
                            estimated_minutes, topic, items, hidden, published_at)
                        VALUES (:id, :version, :type, :cefr, :b, :count, :minutes, :topic, :items::jsonb, false, :at)
                        ON CONFLICT (item_set_id) DO UPDATE SET version = EXCLUDED.version,
                            task_type = EXCLUDED.task_type, cefr = EXCLUDED.cefr, b_mean = EXCLUDED.b_mean,
                            item_count = EXCLUDED.item_count, estimated_minutes = EXCLUDED.estimated_minutes,
                            topic = EXCLUDED.topic, items = EXCLUDED.items, hidden = false,
                            published_at = EXCLUDED.published_at
                        WHERE item_pool.version <= EXCLUDED.version
                        """)
                .param("id", set.itemSetId())
                .param("version", set.version())
                .param("type", set.taskType().name())
                .param("cefr", cefr)
                .param("b", Math.round(set.bMean() * 100) / 100.0)
                .param("count", set.itemCount())
                .param("minutes", Math.round(set.estimatedMinutes() * 10) / 10.0)
                .param("topic", set.topic())
                .param("items", json.writeValueAsString(set.items()))
                .param("at", Sql.ts(set.publishedAt()))
                .update();
    }

    @Override
    public void hide(UUID itemSetId) {
        jdbc.sql("UPDATE item_pool SET hidden = true WHERE item_set_id = :id")
                .param("id", itemSetId)
                .update();
    }

    @Override
    public List<PoolSet> available() {
        return jdbc
                .sql("SELECT * FROM item_pool WHERE NOT hidden ORDER BY item_set_id")
                .query((rs, n) -> {
                    Optional<TaskType> type = TaskType.parse(rs.getString("task_type"));
                    if (type.isEmpty()) {
                        return null;
                    }
                    return new PoolSet(
                            Sql.requiredUuid(rs, "item_set_id"),
                            rs.getInt("version"),
                            type.get(),
                            rs.getBigDecimal("b_mean").doubleValue(),
                            rs.getInt("item_count"),
                            rs.getBigDecimal("estimated_minutes").doubleValue(),
                            rs.getString("topic"),
                            json.readValue(rs.getString("items"), ITEMS),
                            Sql.requiredInstant(rs, "published_at"));
                })
                .list()
                .stream()
                .filter(Objects::nonNull)
                .toList();
    }

    @Override
    public Map<UUID, Instant> seen(UUID userId) {
        Map<UUID, Instant> seen = new HashMap<>();
        jdbc.sql("SELECT item_set_id, seen_at FROM exam_item_seen WHERE user_id = :u")
                .param("u", userId)
                .query((rs, n) -> Map.entry(Sql.requiredUuid(rs, "item_set_id"), Sql.requiredInstant(rs, "seen_at")))
                .list()
                .forEach(entry -> seen.put(entry.getKey(), entry.getValue()));
        return seen;
    }

    @Override
    public void markSeen(UUID userId, Collection<UUID> itemSetIds, Instant at) {
        for (UUID id : itemSetIds) {
            jdbc.sql("""
                            INSERT INTO exam_item_seen (user_id, item_set_id, seen_at) VALUES (:u, :id, :at)
                            ON CONFLICT (user_id, item_set_id) DO UPDATE SET seen_at = EXCLUDED.seen_at
                            """)
                    .param("u", userId)
                    .param("id", id)
                    .param("at", Sql.ts(at))
                    .update();
        }
    }

    @Override
    public void recalibrate(UUID itemSetId, int version, double bMean, java.util.Map<UUID, Double> itemB) {
        java.util.Optional<String> stored = jdbc.sql(
                        "SELECT items::text FROM item_pool WHERE item_set_id = :id AND version = :version FOR UPDATE")
                .param("id", itemSetId)
                .param("version", version)
                .query(String.class)
                .optional();
        if (stored.isEmpty()) {
            return;
        }
        java.util.List<PoolItem> items = json.readValue(stored.get(), ITEMS).stream()
                .map(item -> itemB.containsKey(item.itemId())
                        ? new PoolItem(item.itemId(), item.ordinal(), itemB.get(item.itemId()))
                        : item)
                .toList();
        jdbc.sql("UPDATE item_pool SET items = :items::jsonb, b_mean = :b WHERE item_set_id = :id")
                .param("id", itemSetId)
                .param("items", json.writeValueAsString(items))
                .param("b", Math.round(bMean * 100) / 100.0)
                .update();
    }
}
