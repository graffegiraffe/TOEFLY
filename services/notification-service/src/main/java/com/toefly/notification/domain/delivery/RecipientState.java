package com.toefly.notification.domain.delivery;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * What the policy needs to know about the recipient at the time of an event.
 *
 * @param hasPushDevice the user registered an iOS device (push allowed there)
 * @param immediateToday immediate non-transactional emails and pushes already created in the local day of the user
 * @param lastDigestSentAt when the last comment summary of the user went out
 * @param pendingDigestAt when the comment summary that has not gone out yet is due
 */
public record RecipientState(
        boolean hasPushDevice,
        int immediateToday,
        @Nullable Instant lastDigestSentAt,
        @Nullable Instant pendingDigestAt) {}
