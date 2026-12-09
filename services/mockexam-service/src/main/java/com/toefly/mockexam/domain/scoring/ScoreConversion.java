package com.toefly.mockexam.domain.scoring;

import com.toefly.mockexam.domain.exam.ModuleLevel;
import com.toefly.mockexam.domain.exam.Section;
import java.util.List;

/**
 * {@code score_conversion_table}: minimum raw score of the path (router + module, out of 35) for each band
 * (docs/03 §9.4). The LOWER path is capped at {@code lowerPathMaxBand}.
 */
public record ScoreConversion(int version, List<Row> rows) {

    /** Path maximum the tables are built for. */
    public static final int PATH_MAX = 35;

    public record Row(Section section, ModuleLevel path, int raw, double band) {}

    public ScoreConversion {
        rows = List.copyOf(rows);
    }

    /** Band of the raw path score: the highest band whose minimum the score reaches. */
    public double band(Section section, ModuleLevel path, int raw, double lowerPathMaxBand) {
        double band = rows.stream()
                .filter(row -> row.section() == section && row.path() == path && raw >= row.raw())
                .mapToDouble(Row::band)
                .max()
                .orElse(1.0);
        return path == ModuleLevel.LOWER ? Math.min(band, lowerPathMaxBand) : band;
    }

    /** Raw score on the 35-point scale of the tables when the assembled path had another number of items. */
    public static int scaled(int raw, int max) {
        if (max <= 0) {
            return 0;
        }
        if (max == PATH_MAX) {
            return raw;
        }
        return (int) Math.floor(raw * (double) PATH_MAX / max + 0.5);
    }
}
