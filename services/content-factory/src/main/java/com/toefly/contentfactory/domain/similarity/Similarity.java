package com.toefly.contentfactory.domain.similarity;

import org.jspecify.annotations.Nullable;

/**
 * Closeness of a generated stimulus to the bank (docs/08 §8.7).
 *
 * @param maxCosine cosine to the nearest set of the type; {@code null} when embeddings were not available
 */
public record Similarity(@Nullable Double maxCosine, double maxNgramOverlap, int longestCommonRunWords) {

    static final double REJECT_COSINE = 0.92;
    static final double REJECT_NGRAM = 0.03;
    static final int REJECT_RUN = 12;
    static final double REVIEW_COSINE = 0.85;
    static final double REVIEW_NGRAM = 0.01;
    static final int REVIEW_RUN = 8;

    /** A copy or near-copy: the attempt is regenerated on another topic. */
    public boolean duplicate() {
        return (maxCosine != null && maxCosine > REJECT_COSINE)
                || maxNgramOverlap > REJECT_NGRAM
                || longestCommonRunWords >= REJECT_RUN;
    }

    /** Clearly new: {@code maxCosine < 0.85}, overlap {@code < 1%}, runs {@code < 8} words (auto-approval rule 5). */
    public boolean clearlyNew() {
        return maxCosine != null
                && maxCosine < REVIEW_COSINE
                && maxNgramOverlap < REVIEW_NGRAM
                && longestCommonRunWords < REVIEW_RUN;
    }

    public Similarity worst(Overlap overlap) {
        return new Similarity(
                maxCosine,
                Math.max(maxNgramOverlap, overlap.ngramShare()),
                Math.max(longestCommonRunWords, overlap.longestRun()));
    }
}
