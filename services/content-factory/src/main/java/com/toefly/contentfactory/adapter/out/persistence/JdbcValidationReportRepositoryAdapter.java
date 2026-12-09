package com.toefly.contentfactory.adapter.out.persistence;

import com.toefly.contentfactory.application.port.out.ValidationReportRepository;
import com.toefly.contentfactory.domain.report.ReportVerdict;
import com.toefly.contentfactory.domain.report.StageResult;
import com.toefly.contentfactory.domain.report.ValidationReport;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** {@code validation_report}: stages, draft and payload as jsonb. */
@Component
public class JdbcValidationReportRepositoryAdapter implements ValidationReportRepository {

    private static final TypeReference<List<Map<String, Object>>> STAGES = new TypeReference<>() {};
    private static final TypeReference<LinkedHashMap<String, Object>> TREE = new TypeReference<>() {};

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public JdbcValidationReportRepositoryAdapter(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public void save(ValidationReport report) {
        List<Map<String, Object>> stages = new ArrayList<>();
        for (StageResult stage : report.stages()) {
            Map<String, Object> s = new LinkedHashMap<>();
            s.put("stage", stage.stage());
            s.put("passed", stage.passed());
            s.put("details", stage.details());
            stages.add(s);
        }
        jdbc.sql("""
                        INSERT INTO validation_report (id, generation_job_id, slot_no, attempt, stages,
                            solver_agreement, difficulty_b, difficulty_basis, verdict, recommended_status, model,
                            draft, payload, created_at)
                        VALUES (:id, :job, :slot, :attempt, :stages::jsonb, :agreement, :b, :basis, :verdict,
                            :status, :model, :draft::jsonb, :payload::jsonb, :created)
                        ON CONFLICT (id) DO NOTHING
                        """)
                .param("id", report.id())
                .param("job", report.jobId())
                .param("slot", report.slot())
                .param("attempt", report.attempt())
                .param("stages", json.writeValueAsString(stages))
                .param("agreement", report.solverAgreement())
                .param("b", report.difficultyB())
                .param("basis", report.difficultyBasis())
                .param("verdict", report.verdict().name())
                .param("status", report.recommendedStatus())
                .param("model", report.model())
                .param("draft", json.writeValueAsString(report.draft()))
                .param("payload", json.writeValueAsString(report.payload()))
                .param("created", Timestamp.from(report.createdAt()))
                .update();
    }

    @Override
    public Optional<ValidationReport> findById(UUID id) {
        return jdbc.sql("SELECT * FROM validation_report WHERE id = :id")
                .param("id", id)
                .query(this::report)
                .optional();
    }

    private ValidationReport report(ResultSet rs, int row) throws SQLException {
        List<StageResult> stages = new ArrayList<>();
        for (Map<String, Object> s : json.readValue(rs.getString("stages"), STAGES)) {
            @SuppressWarnings("unchecked")
            Map<String, Object> details = s.get("details") instanceof Map<?, ?> d ? (Map<String, Object>) d : Map.of();
            stages.add(new StageResult(String.valueOf(s.get("stage")), Boolean.TRUE.equals(s.get("passed")), details));
        }
        BigDecimal agreement = rs.getBigDecimal("solver_agreement");
        BigDecimal b = rs.getBigDecimal("difficulty_b");
        return new ValidationReport(
                rs.getObject("id", UUID.class),
                rs.getObject("generation_job_id", UUID.class),
                rs.getInt("slot_no"),
                rs.getInt("attempt"),
                stages,
                agreement == null ? null : agreement.doubleValue(),
                b == null ? null : b.doubleValue(),
                rs.getString("difficulty_basis"),
                ReportVerdict.valueOf(rs.getString("verdict")),
                rs.getString("recommended_status"),
                rs.getString("model"),
                json.readValue(rs.getString("draft"), TREE),
                json.readValue(rs.getString("payload"), TREE),
                rs.getTimestamp("created_at").toInstant());
    }
}
