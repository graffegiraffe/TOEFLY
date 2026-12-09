package com.toefly.mockexam.domain.scoring;

import com.toefly.mockexam.domain.exam.ModuleLevel;
import java.math.BigDecimal;

/** Router of the two-stage sections (docs/03 §9.3, INV-EXM-03, AC-12.02.2). */
public final class Router {

    private Router() {}

    /** {@code correct / items ≥ threshold → UPPER}, otherwise LOWER; compared exactly, without floating point. */
    public static ModuleLevel route(int correct, int items, BigDecimal threshold) {
        if (items <= 0) {
            return ModuleLevel.LOWER;
        }
        return BigDecimal.valueOf(correct).compareTo(threshold.multiply(BigDecimal.valueOf(items))) >= 0
                ? ModuleLevel.UPPER
                : ModuleLevel.LOWER;
    }
}
