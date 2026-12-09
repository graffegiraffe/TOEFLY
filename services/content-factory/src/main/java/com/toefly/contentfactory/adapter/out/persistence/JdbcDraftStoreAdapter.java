package com.toefly.contentfactory.adapter.out.persistence;

import com.toefly.contentfactory.application.port.out.DraftStorePort;
import com.toefly.contentfactory.application.port.out.ItemGeneratorPort;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** {@code generation_draft}: one kept draft per slot. */
@Component
public class JdbcDraftStoreAdapter implements DraftStorePort {

    private static final TypeReference<LinkedHashMap<String, Object>> TREE = new TypeReference<>() {};

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final Clock clock;

    public JdbcDraftStoreAdapter(JdbcClient jdbc, JsonMapper json, Clock clock) {
        this.jdbc = jdbc;
        this.json = json;
        this.clock = clock;
    }

    @Override
    public void keep(UUID jobId, int slot, int attempt, ItemGeneratorPort.Generated generated) {
        jdbc.sql("""
                        INSERT INTO generation_draft (generation_job_id, slot_no, attempt, draft, model, prompt_version,
                            ai_call_id, integrity_flags, created_at)
                        VALUES (:job, :slot, :attempt, :draft::jsonb, :model, :prompt, :call, :flags, :created)
                        ON CONFLICT (generation_job_id, slot_no) DO UPDATE SET attempt = EXCLUDED.attempt,
                            draft = EXCLUDED.draft, model = EXCLUDED.model, prompt_version = EXCLUDED.prompt_version,
                            ai_call_id = EXCLUDED.ai_call_id, integrity_flags = EXCLUDED.integrity_flags,
                            created_at = EXCLUDED.created_at
                        """)
                .param("job", jobId)
                .param("slot", slot)
                .param("attempt", attempt)
                .param("draft", json.writeValueAsString(generated.draft()))
                .param("model", generated.model())
                .param("prompt", generated.promptVersion())
                .param("call", generated.aiCallId())
                .param("flags", generated.integrityFlags().toArray(String[]::new))
                .param("created", Timestamp.from(clock.instant()))
                .update();
    }

    @Override
    public Optional<ItemGeneratorPort.Generated> kept(UUID jobId, int slot, int attempt) {
        return jdbc.sql("""
                        SELECT * FROM generation_draft
                        WHERE generation_job_id = :job AND slot_no = :slot AND attempt = :attempt
                        """)
                .param("job", jobId)
                .param("slot", slot)
                .param("attempt", attempt)
                .query(this::generated)
                .optional();
    }

    @Override
    public void drop(UUID jobId, int slot) {
        jdbc.sql("DELETE FROM generation_draft WHERE generation_job_id = :job AND slot_no = :slot")
                .param("job", jobId)
                .param("slot", slot)
                .update();
    }

    private ItemGeneratorPort.Generated generated(ResultSet rs, int row) throws SQLException {
        Array flags = rs.getArray("integrity_flags");
        return new ItemGeneratorPort.Generated(
                json.readValue(rs.getString("draft"), TREE),
                rs.getString("model"),
                rs.getString("prompt_version"),
                rs.getString("ai_call_id"),
                flags == null ? List.of() : List.of((String[]) flags.getArray()));
    }
}
