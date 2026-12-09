package com.toefly.contentfactory.application.service;

import java.time.Duration;
import org.jspecify.annotations.Nullable;

/**
 * Knobs of the pipeline.
 *
 * @param secondSolverModel model of the second solver ({@code PROVIDER:model}); {@code null} turns it off
 * @param examples few-shot sets per call (docs/08 §8.5: 2, 3 for short types)
 * @param avoidTopics latest topics of the type the generator must not repeat
 * @param retryDelay wait after an unavailable AI when no {@code Retry-After} came
 */
public record FactorySettings(@Nullable String secondSolverModel, int examples, int avoidTopics, Duration retryDelay) {}
