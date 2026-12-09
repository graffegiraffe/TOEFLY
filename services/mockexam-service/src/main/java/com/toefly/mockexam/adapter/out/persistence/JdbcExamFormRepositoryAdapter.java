package com.toefly.mockexam.adapter.out.persistence;

import com.toefly.mockexam.application.port.out.ExamFormRepository;
import com.toefly.mockexam.domain.form.ExamForm;
import com.toefly.mockexam.domain.form.FormModule;
import java.time.Instant;
import java.util.Collection;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
public class JdbcExamFormRepositoryAdapter implements ExamFormRepository {

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public JdbcExamFormRepositoryAdapter(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public void sync(Collection<ExamForm> forms, Collection<ExamForm> active, Instant at) {
        for (ExamForm form : forms) {
            jdbc.sql("""
                            INSERT INTO exam_form (id, kind, version, active, router_threshold, lower_path_max_band,
                                created_at)
                            VALUES (:id, :kind, :version, false, :threshold, :maxBand, :at)
                            ON CONFLICT (id) DO UPDATE SET router_threshold = EXCLUDED.router_threshold,
                                lower_path_max_band = EXCLUDED.lower_path_max_band
                            """)
                    .param("id", form.id())
                    .param("kind", form.kind().name())
                    .param("version", form.version())
                    .param("threshold", form.routerThreshold())
                    .param("maxBand", form.lowerPathMaxBand())
                    .param("at", Sql.ts(at))
                    .update();
            jdbc.sql("DELETE FROM exam_form_module WHERE form_id = :id")
                    .param("id", form.id())
                    .update();
            int position = 0;
            for (FormModule module : form.modules()) {
                jdbc.sql("""
                                INSERT INTO exam_form_module (form_id, position, section, level, composition,
                                    item_count, time_limit_seconds)
                                VALUES (:form, :position, :section, :level, :composition::jsonb, :items, :seconds)
                                """)
                        .param("form", form.id())
                        .param("position", position++)
                        .param("section", module.section().name())
                        .param(
                                "level",
                                module.level() == null ? null : module.level().name())
                        .param("composition", json.writeValueAsString(module.composition()))
                        .param("items", module.itemCount())
                        .param("seconds", module.timeLimitSeconds())
                        .update();
            }
        }
        jdbc.sql("UPDATE exam_form SET active = (id = ANY (:ids::uuid[]))")
                .param("ids", Sql.uuidArray(active.stream().map(ExamForm::id).toList()))
                .update();
    }
}
