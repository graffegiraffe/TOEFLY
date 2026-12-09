package com.toefly.mockexam.adapter.out.persistence;

import com.toefly.mockexam.application.port.out.ExamSessionRepository;
import com.toefly.mockexam.domain.exam.ExamKind;
import com.toefly.mockexam.domain.exam.ModuleLevel;
import com.toefly.mockexam.domain.exam.ModuleStage;
import com.toefly.mockexam.domain.exam.Section;
import com.toefly.mockexam.domain.session.ExamSession;
import com.toefly.mockexam.domain.session.ExamSessionStatus;
import com.toefly.mockexam.domain.session.ItemResult;
import com.toefly.mockexam.domain.session.ModulePlan;
import com.toefly.mockexam.domain.session.ModuleStatus;
import com.toefly.mockexam.domain.session.SessionModule;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@Component
public class JdbcExamSessionRepositoryAdapter implements ExamSessionRepository {

    private static final TypeReference<Map<Section, ModuleLevel>> ROUTING = new TypeReference<>() {};
    private static final TypeReference<Map<ModuleLevel, ModulePlan>> CANDIDATES = new TypeReference<>() {};
    private static final TypeReference<List<ItemResult>> RESULTS = new TypeReference<>() {};

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public JdbcExamSessionRepositoryAdapter(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public Optional<ExamSession> find(UUID sessionId) {
        return one("SELECT * FROM exam_session WHERE id = :p1", sessionId, null);
    }

    @Override
    public Optional<ExamSession> findByStartKey(UUID userId, UUID startKey) {
        return one("SELECT * FROM exam_session WHERE user_id = :p1 AND start_key = :p2", userId, startKey);
    }

    @Override
    public Optional<ExamSession> findActive(UUID userId) {
        return one("SELECT * FROM exam_session WHERE user_id = :p1 AND status = 'IN_PROGRESS'", userId, null);
    }

    @Override
    public void save(ExamSession session) {
        boolean exists = jdbc.sql("SELECT count(*) FROM exam_session WHERE id = :id")
                        .param("id", session.id())
                        .query(Long.class)
                        .single()
                > 0;
        MapSqlParameterSource params = sessionParams(session);
        if (!exists) {
            jdbc.sql("""
                            INSERT INTO exam_session (id, user_id, form_id, kind, status, week_task_id, started_at,
                                completed_at, routing, router_threshold, lower_path_max_band, speaking_skipped,
                                start_key, report, version)
                            VALUES (:id, :user, :form, :kind, :status, :weekTask, :started, :completed,
                                :routing::jsonb, :threshold, :maxBand, :skipped, :startKey, :report::jsonb, :version)
                            """).paramSource(params).update();
        } else {
            int updated = jdbc.sql("""
                            UPDATE exam_session SET status = :status, completed_at = :completed,
                                routing = :routing::jsonb, speaking_skipped = :skipped, version = version + 1
                            WHERE id = :id AND version = :version
                            """).paramSource(params).update();
            if (updated != 1) {
                throw new OptimisticLockingFailureException("exam_session " + session.id() + " changed concurrently");
            }
        }
        for (SessionModule module : session.modules()) {
            jdbc.sql("""
                            INSERT INTO exam_session_module (id, session_id, position, section, stage, level, plan,
                                candidates, status, started_at, deadline_at, submitted_at, results, submission_ids,
                                submit_key, raw_score, max_score)
                            VALUES (:id, :session, :position, :section, :stage, :level, :plan::jsonb,
                                :candidates::jsonb, :status, :started, :deadline, :submitted, :results::jsonb,
                                :submissions::uuid[], :submitKey, :raw, :max)
                            ON CONFLICT (id) DO UPDATE SET level = EXCLUDED.level, plan = EXCLUDED.plan,
                                status = EXCLUDED.status, started_at = EXCLUDED.started_at,
                                deadline_at = EXCLUDED.deadline_at, submitted_at = EXCLUDED.submitted_at,
                                results = EXCLUDED.results, submission_ids = EXCLUDED.submission_ids,
                                submit_key = EXCLUDED.submit_key, raw_score = EXCLUDED.raw_score,
                                max_score = EXCLUDED.max_score
                            """).paramSource(moduleParams(session.id(), module)).update();
        }
    }

    @Override
    public List<ExamSession> list(
            UUID userId,
            @Nullable ExamKind kind,
            @Nullable ExamSessionStatus status,
            @Nullable Cursor after,
            int limit) {
        List<Row> rows = jdbc.sql("""
                        SELECT * FROM exam_session
                        WHERE user_id = :user
                          AND (CAST(:kind AS text) IS NULL OR kind = :kind)
                          AND (CAST(:status AS text) IS NULL OR status = :status)
                          AND (CAST(:at AS timestamptz) IS NULL OR (started_at, id) < (:at, :id))
                        ORDER BY started_at DESC, id DESC
                        LIMIT :limit
                        """)
                .param("user", userId)
                .param("kind", kind == null ? null : kind.name())
                .param("status", status == null ? null : status.name())
                .param("at", after == null ? null : Sql.ts(after.at()))
                .param("id", after == null ? null : after.id())
                .param("limit", limit)
                .query((rs, n) -> row(rs))
                .list();
        return assemble(rows);
    }

    @Override
    public List<UUID> withExpiredModule(Instant now, int limit) {
        return jdbc.sql("""
                        SELECT s.id FROM exam_session s
                        JOIN exam_session_module m ON m.session_id = s.id
                        WHERE s.status = 'IN_PROGRESS' AND m.status = 'IN_PROGRESS' AND m.deadline_at <= :now
                        ORDER BY m.deadline_at
                        LIMIT :limit
                        """)
                .param("now", Sql.ts(now))
                .param("limit", limit)
                .query(UUID.class)
                .list();
    }

    @Override
    public List<UUID> startedBefore(Instant startedBefore, int limit) {
        return jdbc.sql("""
                        SELECT id FROM exam_session WHERE status = 'IN_PROGRESS' AND started_at <= :before
                        ORDER BY started_at LIMIT :limit
                        """)
                .param("before", Sql.ts(startedBefore))
                .param("limit", limit)
                .query(UUID.class)
                .list();
    }

    private Optional<ExamSession> one(String sql, UUID first, @Nullable UUID second) {
        List<Row> rows = jdbc.sql(sql)
                .param("p1", first)
                .param("p2", second)
                .query((rs, n) -> row(rs))
                .list();
        return assemble(rows).stream().findFirst();
    }

    private List<ExamSession> assemble(List<Row> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<UUID, List<SessionModule>> modules =
                modules(rows.stream().map(Row::id).toList());
        List<ExamSession> sessions = new ArrayList<>();
        for (Row row : rows) {
            sessions.add(new ExamSession(
                    row.id(),
                    row.userId(),
                    row.formId(),
                    row.kind(),
                    row.status(),
                    row.weekTaskId(),
                    row.startedAt(),
                    row.completedAt(),
                    json.readValue(row.routing(), ROUTING),
                    row.threshold(),
                    row.maxBand(),
                    row.skipped(),
                    row.startKey(),
                    modules.getOrDefault(row.id(), List.of()),
                    json.readValue(row.report(), ExamSession.AssemblyReport.class),
                    row.version()));
        }
        return sessions;
    }

    private Map<UUID, List<SessionModule>> modules(Collection<UUID> sessionIds) {
        Map<UUID, List<SessionModule>> modules = new HashMap<>();
        jdbc.sql("""
                        SELECT * FROM exam_session_module WHERE session_id = ANY (:ids::uuid[])
                        ORDER BY session_id, position
                        """)
                .param("ids", Sql.uuidArray(sessionIds))
                .query((rs, n) -> new OwnedModule(Sql.requiredUuid(rs, "session_id"), module(rs)))
                .list()
                .forEach(owned -> modules.computeIfAbsent(owned.sessionId(), key -> new ArrayList<>())
                        .add(owned.module()));
        return modules;
    }

    private SessionModule module(ResultSet rs) throws SQLException {
        String plan = rs.getString("plan");
        String level = rs.getString("level");
        return new SessionModule(
                Sql.requiredUuid(rs, "id"),
                rs.getInt("position"),
                Section.valueOf(rs.getString("section")),
                ModuleStage.valueOf(rs.getString("stage")),
                level == null ? null : ModuleLevel.valueOf(level),
                json.readValue(rs.getString("candidates"), CANDIDATES),
                plan == null ? null : json.readValue(plan, ModulePlan.class),
                ModuleStatus.valueOf(rs.getString("status")),
                Sql.instant(rs, "started_at"),
                Sql.instant(rs, "deadline_at"),
                Sql.instant(rs, "submitted_at"),
                json.readValue(rs.getString("results"), RESULTS),
                Sql.uuids(rs.getArray("submission_ids")),
                Sql.uuid(rs, "submit_key"));
    }

    private MapSqlParameterSource sessionParams(ExamSession s) {
        return new MapSqlParameterSource()
                .addValue("id", s.id())
                .addValue("user", s.userId())
                .addValue("form", s.formId())
                .addValue("kind", s.kind().name())
                .addValue("status", s.status().name())
                .addValue("weekTask", s.weekTaskId())
                .addValue("started", Sql.ts(s.startedAt()))
                .addValue("completed", Sql.ts(s.completedAt()))
                .addValue("routing", json.writeValueAsString(s.routing()))
                .addValue("threshold", s.routerThreshold())
                .addValue("maxBand", s.lowerPathMaxBand())
                .addValue("skipped", s.speakingSkipped())
                .addValue("startKey", s.startKey())
                .addValue("report", json.writeValueAsString(s.report()))
                .addValue("version", s.version());
    }

    private MapSqlParameterSource moduleParams(UUID sessionId, SessionModule m) {
        boolean submitted = m.status() == ModuleStatus.SUBMITTED;
        return new MapSqlParameterSource()
                .addValue("id", m.id())
                .addValue("session", sessionId)
                .addValue("position", m.position())
                .addValue("section", m.section().name())
                .addValue("stage", m.stage().name())
                .addValue("level", m.level() == null ? null : m.level().name())
                .addValue("plan", m.plan().map(json::writeValueAsString).orElse(null))
                .addValue("candidates", json.writeValueAsString(m.candidates()))
                .addValue("status", m.status().name())
                .addValue("started", Sql.ts(m.startedAt()))
                .addValue("deadline", Sql.ts(m.deadlineAt()))
                .addValue("submitted", Sql.ts(m.submittedAt()))
                .addValue("results", json.writeValueAsString(m.results()))
                .addValue("submissions", Sql.uuidArray(m.submissionIds()))
                .addValue("submitKey", m.submitKey())
                .addValue("raw", submitted ? m.correct() : null)
                .addValue("max", submitted ? m.scoredItems() : null);
    }

    private static Row row(ResultSet rs) throws SQLException {
        return new Row(
                Sql.requiredUuid(rs, "id"),
                Sql.requiredUuid(rs, "user_id"),
                Sql.requiredUuid(rs, "form_id"),
                ExamKind.valueOf(rs.getString("kind")),
                ExamSessionStatus.valueOf(rs.getString("status")),
                Sql.uuid(rs, "week_task_id"),
                Sql.requiredInstant(rs, "started_at"),
                Sql.instant(rs, "completed_at"),
                rs.getString("routing"),
                rs.getBigDecimal("router_threshold"),
                rs.getBigDecimal("lower_path_max_band").doubleValue(),
                rs.getBoolean("speaking_skipped"),
                Sql.requiredUuid(rs, "start_key"),
                rs.getString("report"),
                rs.getInt("version"));
    }

    private record OwnedModule(UUID sessionId, SessionModule module) {}

    private record Row(
            UUID id,
            UUID userId,
            UUID formId,
            ExamKind kind,
            ExamSessionStatus status,
            @Nullable UUID weekTaskId,
            Instant startedAt,
            @Nullable Instant completedAt,
            String routing,
            java.math.BigDecimal threshold,
            double maxBand,
            boolean skipped,
            UUID startKey,
            String report,
            int version) {}
}
