package com.toefly.mockexam.application.port.out;

import com.toefly.mockexam.domain.scoring.ScoreConversion;

/** The raw → band tables of {@code score_conversion_table} (docs/03 §9.4). */
public interface ScoreConversionRepository {

    ScoreConversion latest();
}
