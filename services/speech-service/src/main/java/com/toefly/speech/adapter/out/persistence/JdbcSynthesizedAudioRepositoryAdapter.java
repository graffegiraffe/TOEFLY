package com.toefly.speech.adapter.out.persistence;

import com.toefly.speech.application.port.out.SynthesizedAudioRepository;
import com.toefly.speech.domain.synthesis.AudioPurpose;
import com.toefly.speech.domain.synthesis.SynthesizedAudio;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
public class JdbcSynthesizedAudioRepositoryAdapter implements SynthesizedAudioRepository {

    private final JdbcClient jdbc;

    public JdbcSynthesizedAudioRepositoryAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<SynthesizedAudio> find(String key) {
        return jdbc.sql("SELECT * FROM synthesized_audio WHERE key = :key")
                .param("key", key)
                .query((rs, row) -> new SynthesizedAudio(
                        rs.getString("key"),
                        rs.getString("voice"),
                        rs.getString("text"),
                        AudioPurpose.valueOf(rs.getString("purpose")),
                        rs.getLong("size_bytes"),
                        rs.getLong("duration_ms"),
                        rs.getTimestamp("created_at").toInstant()))
                .optional();
    }

    @Override
    public void save(SynthesizedAudio audio) {
        jdbc.sql("""
                        INSERT INTO synthesized_audio (key, voice, text, purpose, size_bytes, duration_ms, created_at)
                        VALUES (:key, :voice, :text, :purpose, :size, :duration, :created)
                        ON CONFLICT (key) DO NOTHING
                        """)
                .param("key", audio.key())
                .param("voice", audio.voice())
                .param("text", audio.text())
                .param("purpose", audio.purpose().name())
                .param("size", audio.sizeBytes())
                .param("duration", audio.durationMs())
                .param("created", timestamp(audio.createdAt()))
                .update();
    }

    private static java.sql.@org.jspecify.annotations.Nullable Timestamp timestamp(
            java.time.@org.jspecify.annotations.Nullable Instant at) {
        return at == null ? null : java.sql.Timestamp.from(at);
    }
}
