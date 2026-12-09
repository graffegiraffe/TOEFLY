package com.toefly.content.adapter.out.persistence;

import com.toefly.content.application.port.out.GenerationStorePort;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** {@code item_set_generation}: the generation block and the request of a GENERATED set. */
@Repository
public class JdbcGenerationStoreAdapter implements GenerationStorePort {

    private final JdbcClient jdbc;

    public JdbcGenerationStoreAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void save(Generation g, String promptVersion, String modelId, String recommendedStatus, Instant now) {
        jdbc.sql("""
                        INSERT INTO item_set_generation (item_set_id, request_id, job_id, prompt_version, model_id,
                            recommended_status, generation, created_at)
                        VALUES (:id, :request, :job, :prompt, :model, :status, :generation::jsonb, :now)
                        ON CONFLICT (item_set_id) DO NOTHING
                        """)
                .param("id", g.itemSetId())
                .param("request", g.requestId())
                .param("job", g.jobId())
                .param("prompt", promptVersion)
                .param("model", modelId)
                .param("status", recommendedStatus)
                .param("generation", g.generationJson())
                .param("now", Timestamp.from(now))
                .update();
    }

    @Override
    public Optional<Generation> find(UUID itemSetId) {
        return jdbc.sql("SELECT item_set_id, request_id, job_id, generation::text AS g FROM item_set_generation"
                        + " WHERE item_set_id = :id")
                .param("id", itemSetId)
                .query((rs, n) -> new Generation(
                        rs.getObject("item_set_id", UUID.class),
                        rs.getObject("request_id", UUID.class),
                        rs.getObject("job_id", UUID.class),
                        rs.getString("g")))
                .optional();
    }
}
