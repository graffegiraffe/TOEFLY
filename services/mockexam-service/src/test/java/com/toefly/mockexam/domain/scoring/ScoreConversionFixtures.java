package com.toefly.mockexam.domain.scoring;

import static com.toefly.mockexam.domain.exam.ModuleLevel.LOWER;
import static com.toefly.mockexam.domain.exam.ModuleLevel.UPPER;
import static com.toefly.mockexam.domain.exam.Section.LISTENING;
import static com.toefly.mockexam.domain.exam.Section.READING;

import com.toefly.mockexam.domain.exam.ModuleLevel;
import com.toefly.mockexam.domain.exam.Section;
import java.util.ArrayList;
import java.util.List;

/** {@code score_conversion_table} version 1 exactly as in docs/03 §9.4. */
public final class ScoreConversionFixtures {

    private static final double[] BANDS = {6.0, 5.5, 5.0, 4.5, 4.0, 3.5, 3.0, 2.5, 2.0, 1.5, 1.0};

    private ScoreConversionFixtures() {}

    public static ScoreConversion v1() {
        List<ScoreConversion.Row> rows = new ArrayList<>();
        add(rows, READING, LOWER, new int[] {-1, -1, 30, 28, 24, 16, 9, 5, 4, 3, 0});
        add(rows, READING, UPPER, new int[] {34, 31, 27, 24, 19, 12, 6, 3, 2, 2, 0});
        add(rows, LISTENING, LOWER, new int[] {-1, -1, 30, 27, 23, 16, 8, 5, 3, 3, 0});
        add(rows, LISTENING, UPPER, new int[] {34, 31, 28, 24, 19, 12, 6, 3, 2, 2, 0});
        return new ScoreConversion(1, rows);
    }

    private static void add(List<ScoreConversion.Row> rows, Section section, ModuleLevel path, int[] raw) {
        for (int i = 0; i < BANDS.length; i++) {
            if (raw[i] >= 0) {
                rows.add(new ScoreConversion.Row(section, path, raw[i], BANDS[i]));
            }
        }
    }
}
