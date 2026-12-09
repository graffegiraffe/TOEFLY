package com.toefly.notification.domain.delivery;

import com.toefly.notification.domain.notification.NotificationChannel;
import com.toefly.notification.domain.notification.NotificationStatus;
import com.toefly.notification.domain.notification.NotificationType;
import com.toefly.notification.domain.preference.NotificationPreference;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Which channels a notification takes and when (docs/12 phase 11b, decision 3):
 *
 * <ul>
 *   <li>{@code IN_APP} right away when it is on for the type;
 *   <li>one external channel: {@code PUSH} when the user has a device and push is on, otherwise {@code EMAIL}
 *       (INV-NTF-06, AC-19.03.2); transactional types always by email;
 *   <li>quiet hours defer the external channel to their end (INV-NTF-02); transactional types ignore them;
 *   <li>at most {@value #DAILY_LIMIT} immediate non-transactional external notifications a local day, the rest only
 *       in-app (INV-NTF-03); comments go as a summary at most once an hour and do not count.
 * </ul>
 */
public final class DeliveryPolicy {

    public static final int DAILY_LIMIT = 3;
    public static final Duration DIGEST_INTERVAL = Duration.ofHours(1);

    private DeliveryPolicy() {}

    public static List<PlannedDelivery> plan(
            NotificationType type, NotificationPreference preference, RecipientState state, Instant at, Instant now) {
        List<PlannedDelivery> plan = new ArrayList<>(2);
        plan.add(
                preference.enabled(type, NotificationChannel.IN_APP)
                        ? new PlannedDelivery(NotificationChannel.IN_APP, NotificationStatus.PENDING, at, false, null)
                        : suppressed(NotificationChannel.IN_APP, at, PlannedDelivery.PREFERENCE));
        plan.add(external(type, preference, state, at, now));
        return plan;
    }

    static PlannedDelivery external(
            NotificationType type, NotificationPreference preference, RecipientState state, Instant at, Instant now) {
        if (type.transactional()) {
            return new PlannedDelivery(NotificationChannel.EMAIL, NotificationStatus.PENDING, at, false, null);
        }
        NotificationChannel channel;
        if (state.hasPushDevice() && preference.enabled(type, NotificationChannel.PUSH)) {
            channel = NotificationChannel.PUSH;
        } else if (preference.enabled(type, NotificationChannel.EMAIL)) {
            channel = NotificationChannel.EMAIL;
        } else {
            return suppressed(
                    state.hasPushDevice() ? NotificationChannel.PUSH : NotificationChannel.EMAIL,
                    at,
                    PlannedDelivery.PREFERENCE);
        }
        if (preference.quietHours().contains(at, preference.zone())) {
            Instant end = preference.quietHours().endAfter(at, preference.zone());
            if (type == NotificationType.COMMENT_ADDED && nextDigest(state, at).isAfter(end)) {
                end = nextDigest(state, at);
            }
            return new PlannedDelivery(channel, NotificationStatus.DEFERRED, end, false, PlannedDelivery.QUIET_HOURS);
        }
        if (type == NotificationType.COMMENT_ADDED) {
            Instant next = nextDigest(state, at);
            boolean later = next.isAfter(at);
            return new PlannedDelivery(
                    channel,
                    NotificationStatus.PENDING,
                    later ? next : at,
                    false,
                    later ? PlannedDelivery.DIGEST : null);
        }
        if (!at.isAfter(now) && state.immediateToday() >= DAILY_LIMIT) {
            return suppressed(channel, at, PlannedDelivery.DAILY_LIMIT);
        }
        return new PlannedDelivery(channel, NotificationStatus.PENDING, at, !at.isAfter(now), null);
    }

    /** The comment summary joins a pending one, else waits an hour after the last one (AC-19.07.3). */
    static Instant nextDigest(RecipientState state, Instant at) {
        if (state.pendingDigestAt() != null) {
            return state.pendingDigestAt();
        }
        Instant last = state.lastDigestSentAt();
        return last == null ? at : last.plus(DIGEST_INTERVAL);
    }

    private static PlannedDelivery suppressed(NotificationChannel channel, Instant at, String reason) {
        return new PlannedDelivery(channel, NotificationStatus.SUPPRESSED, at, false, reason);
    }
}
