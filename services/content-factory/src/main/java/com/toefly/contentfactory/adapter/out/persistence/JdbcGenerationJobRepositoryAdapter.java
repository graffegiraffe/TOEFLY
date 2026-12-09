package com.toefly.contentfactory.adapter.out.persistence;

import com.toefly.contentfactory.application.port.out.GenerationJobRepository;
import com.toefly.contentfactory.domain.job.GenerationJob;
import com.toefly.contentfactory.domain.job.GenerationJobStatus;
import com.toefly.contentfactory.domain.job.GenerationOrigin;
import com.toefly.contentfactory.domain.job.GenerationPriority;
import com.toefly.contentfactory.domain.job.GenerationRequest;
import com.toefly.contentfactory.domain.job.Slot;
import com.toefly.contentfactory.domain.job.SlotStatus;
import com.toefly.contentfactory.domain.task.Cefr;
import com.toefly.contentfactory.domain.task.TaskType;
import java.math.BigDecimal;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** {@code generation_job} with its {@code generation_slot} rows. */
@Component
public class JdbcGenerationJobRepositoryAdapter implements GenerationJobRepository {

    private final JdbcClient jdbc;

    public JdbcGenerationJobRepositoryAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<GenerationJob> findById(UUID id) {
        return one("SELECT * FROM generation_job WHERE id = :id", id);
    }

    @Override
    public Optional<GenerationJob> findByRequestId(UUID requestId) {
        return one("SELECT * FROM generation_job WHERE request_id = :id", requestId);
    }

    @Override
    public boolean insert(GenerationJob job) {
        GenerationRequest r = job.request();
        int inserted = jdbc.sql("""
                        INSERT INTO generation_job (id, request_id, origin, priority, task_type, count, target_cefr,
                            target_difficulty, topic_area, skill_focus, requested_by, deadline_at, status,
                            prompt_version, model_id, last_error, created_at, updated_at, next_run_at,
                            unavailable_since, finished_at)
                        VALUES (:id, :request, :origin, :priority, :type, :count, :cefr, :difficulty, :topic,
                            :skills, :by, :deadline, :status, :prompt, :model, :error, :created, :updated, :next,
                            :since, :finished)
                        ON CONFLICT (request_id) DO NOTHING
                        """)
                .param("id", job.id())
                .param("request", r.requestId())
                .param("origin", r.origin().name())
                .param("priority", r.priority().name())
                .param("type", r.taskType().name())
                .param("count", r.count())
                .param("cefr", r.targetCefr() == null ? null : r.targetCefr().name())
                .param("difficulty", r.targetDifficulty())
                .param("topic", r.topicArea())
                .param("skills", r.skillFocus().toArray(String[]::new))
                .param("by", r.requestedBy())
                .param("deadline", ts(r.deadlineAt()))
                .param("status", job.status().name())
                .param("prompt", job.promptVersion())
                .param("model", job.modelId())
                .param("error", job.lastError())
                .param("created", ts(job.createdAt()))
                .param("updated", ts(job.updatedAt()))
                .param("next", ts(job.nextRunAt()))
                .param("since", ts(job.unavailableSince()))
                .param("finished", ts(job.finishedAt()))
                .update();
        if (inserted == 0) {
            return false;
        }
        job.slots().forEach(slot -> upsertSlot(job.id(), slot, job.updatedAt()));
        return true;
    }

    @Override
    public void save(GenerationJob job) {
        jdbc.sql("""
                        UPDATE generation_job SET status = :status, prompt_version = :prompt, model_id = :model,
                            last_error = :error, updated_at = :updated, next_run_at = :next,
                            unavailable_since = :since, finished_at = :finished
                        WHERE id = :id
                        """)
                .param("id", job.id())
                .param("status", job.status().name())
                .param("prompt", job.promptVersion())
                .param("model", job.modelId())
                .param("error", job.lastError())
                .param("updated", ts(job.updatedAt()))
                .param("next", ts(job.nextRunAt()))
                .param("since", ts(job.unavailableSince()))
                .param("finished", ts(job.finishedAt()))
                .update();
        job.slots().forEach(slot -> upsertSlot(job.id(), slot, job.updatedAt()));
    }

    @Override
    public Optional<GenerationJob> nextDue(Instant now) {
        return jdbc.sql("""
                        SELECT * FROM generation_job
                        WHERE status NOT IN ('COMPLETED', 'PARTIAL', 'FAILED') AND next_run_at <= :now
                        ORDER BY priority DESC, next_run_at, created_at
                        LIMIT 1
                        """).param("now", ts(now)).query(this::job).optional();
    }

    @Override
    public List<GenerationJob> page(
            @Nullable GenerationJobStatus status, @Nullable TaskType taskType, @Nullable UUID after, int limit) {
        StringBuilder sql = new StringBuilder("SELECT * FROM generation_job j WHERE true");
        if (status != null) {
            sql.append(" AND j.status = :status");
        }
        if (taskType != null) {
            sql.append(" AND j.task_type = :type");
        }
        if (after != null) {
            sql.append(" AND (j.created_at, j.id) < (SELECT created_at, id FROM generation_job WHERE id = :after)");
        }
        sql.append(" ORDER BY j.created_at DESC, j.id DESC LIMIT :limit");
        var statement = jdbc.sql(sql.toString()).param("limit", limit);
        if (status != null) {
            statement = statement.param("status", status.name());
        }
        if (taskType != null) {
            statement = statement.param("type", taskType.name());
        }
        if (after != null) {
            statement = statement.param("after", after);
        }
        return statement.query(this::job).list();
    }

    @Override
    public List<String> recentTopics(TaskType type, int limit) {
        return jdbc.sql("""
                        SELECT s.topic FROM generation_slot s JOIN generation_job j ON j.id = s.job_id
                        WHERE j.task_type = :type AND s.topic IS NOT NULL
                        ORDER BY s.updated_at DESC LIMIT :limit
                        """)
                .param("type", type.name())
                .param("limit", limit)
                .query(String.class)
                .list();
    }

    private void upsertSlot(UUID jobId, Slot slot, Instant now) {
        jdbc.sql("""
                        INSERT INTO generation_slot (job_id, slot_no, seed, status, attempts, item_set_id, report_id,
                            topic, feedback, fixed, updated_at)
                        VALUES (:job, :no, :seed, :status, :attempts, :itemSet, :report, :topic, :feedback, :fixed,
                            :updated)
                        ON CONFLICT (job_id, slot_no) DO UPDATE SET status = EXCLUDED.status,
                            attempts = EXCLUDED.attempts, item_set_id = EXCLUDED.item_set_id,
                            report_id = EXCLUDED.report_id, topic = EXCLUDED.topic, feedback = EXCLUDED.feedback,
                            fixed = EXCLUDED.fixed,
                            updated_at = CASE WHEN generation_slot.status = EXCLUDED.status
                                AND generation_slot.attempts = EXCLUDED.attempts
                                THEN generation_slot.updated_at ELSE EXCLUDED.updated_at END
                        """)
                .param("job", jobId)
                .param("no", slot.number())
                .param("seed", slot.seed())
                .param("status", slot.status().name())
                .param("attempts", slot.attempts())
                .param("itemSet", slot.itemSetId())
                .param("report", slot.reportId())
                .param("topic", slot.topic() == null ? null : cut(slot.topic(), 200))
                .param("feedback", slot.feedback())
                .param("fixed", slot.fixed())
                .param("updated", ts(now))
                .update();
    }

    private Optional<GenerationJob> one(String sql, UUID id) {
        return jdbc.sql(sql).param("id", id).query(this::job).optional();
    }

    private GenerationJob job(ResultSet rs, int row) throws SQLException {
        UUID id = rs.getObject("id", UUID.class);
        BigDecimal difficulty = rs.getBigDecimal("target_difficulty");
        String cefr = rs.getString("target_cefr");
        GenerationRequest request = new GenerationRequest(
                rs.getObject("request_id", UUID.class),
                GenerationOrigin.valueOf(rs.getString("origin")),
                GenerationPriority.valueOf(rs.getString("priority")),
                TaskType.valueOf(rs.getString("task_type")),
                rs.getInt("count"),
                cefr == null ? null : Cefr.valueOf(cefr.strip()),
                difficulty == null ? null : difficulty.doubleValue(),
                rs.getString("topic_area"),
                strings(rs.getArray("skill_focus")),
                rs.getString("requested_by"),
                instant(rs, "deadline_at"));
        return new GenerationJob(
                id,
                request,
                GenerationJobStatus.valueOf(rs.getString("status")),
                slots(id),
                rs.getString("prompt_version"),
                rs.getString("model_id"),
                rs.getString("last_error"),
                required(rs, "created_at"),
                required(rs, "updated_at"),
                required(rs, "next_run_at"),
                instant(rs, "unavailable_since"),
                instant(rs, "finished_at"));
    }

    private List<Slot> slots(UUID jobId) {
        return jdbc.sql("SELECT * FROM generation_slot WHERE job_id = :id ORDER BY slot_no")
                .param("id", jobId)
                .query((rs, row) -> new Slot(
                        rs.getInt("slot_no"),
                        rs.getLong("seed"),
                        SlotStatus.valueOf(rs.getString("status")),
                        rs.getInt("attempts"),
                        rs.getObject("item_set_id", UUID.class),
                        rs.getObject("report_id", UUID.class),
                        rs.getString("topic"),
                        rs.getString("feedback"),
                        rs.getBoolean("fixed")))
                .list();
    }

    static List<String> strings(@Nullable Array array) throws SQLException {
        if (array == null) {
            return List.of();
        }
        return new ArrayList<>(Arrays.asList((String[]) array.getArray()));
    }

    static @Nullable Timestamp ts(@Nullable Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }

    static @Nullable Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    static Instant required(ResultSet rs, String column) throws SQLException {
        Instant value = instant(rs, column);
        if (value == null) {
            throw new SQLException(column + " is null");
        }
        return value;
    }

    static String cut(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max);
    }
}
