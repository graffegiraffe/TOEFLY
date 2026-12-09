package com.toefly.mockexam.domain.form;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** An item of a published set with its difficulty; {@code b} is null for AI-scored items. */
public record PoolItem(UUID itemId, int ordinal, @Nullable Double b) {}
