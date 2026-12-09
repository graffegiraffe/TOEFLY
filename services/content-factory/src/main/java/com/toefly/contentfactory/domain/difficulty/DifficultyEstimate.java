package com.toefly.contentfactory.domain.difficulty;

import com.toefly.contentfactory.domain.task.Cefr;
import java.util.Map;

/**
 * Starting difficulty of a generated set (docs/08 §9.1 with the bank scale of docs/03 §7.5).
 *
 * @param bText difficulty of the text from its metrics, logits
 * @param itemB difficulty of each closed item by ordinal ({@code 0.5·bTarget + 0.5·bText + δ(subskill)})
 * @param meanB mean of {@code itemB}, or {@code bText} for open tasks
 * @param cefrEstimate level nearest to the text before the shift is clamped
 */
public record DifficultyEstimate(
        double bTarget, double bText, Map<Integer, Double> itemB, double meanB, Cefr cefrEstimate) {

    public DifficultyEstimate {
        itemB = Map.copyOf(itemB);
    }
}
