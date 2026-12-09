package com.toefly.content.application.port.out;

import java.util.List;
import java.util.UUID;

/** Texts of the EXTRACTED sets for the copy check (docs/08 §8.7). */
public interface BankTextPort {

    record BankText(UUID itemSetId, String text) {}

    List<BankText> extractedTexts();
}
