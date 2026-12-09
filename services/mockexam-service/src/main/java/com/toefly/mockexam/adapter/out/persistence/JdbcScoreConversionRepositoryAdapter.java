package com.toefly.mockexam.adapter.out.persistence;

import com.toefly.mockexam.application.port.out.ScoreConversionRepository;
import com.toefly.mockexam.domain.exam.ModuleLevel;
import com.toefly.mockexam.domain.exam.Section;
import com.toefly.mockexam.domain.scoring.ScoreConversion;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
public class JdbcScoreConversionRepositoryAdapter implements ScoreConversionRepository {

    private final JdbcClient jdbc;

    public JdbcScoreConversionRepositoryAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public ScoreConversion latest() {
        int version = jdbc.sql("SELECT coalesce(max(version), 0) FROM score_conversion_table")
                .query(Integer.class)
                .single();
        return new ScoreConversion(
                version,
                jdbc.sql("SELECT section, path, raw, band FROM score_conversion_table WHERE version = :v")
                        .param("v", version)
                        .query((rs, n) -> new ScoreConversion.Row(
                                Section.valueOf(rs.getString("section")),
                                ModuleLevel.valueOf(rs.getString("path")),
                                rs.getInt("raw"),
                                rs.getBigDecimal("band").doubleValue()))
                        .list());
    }
}
