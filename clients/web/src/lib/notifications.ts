import type {
  ChannelSwitches,
  Notification,
  NotificationPreferences,
  NotificationPreferencesRequest,
  NotificationType,
} from '@/api/generated/notification';

// Notifications center (docs/07 §5.18), Settings → Notifications (§5.19) and the unsubscribe page (AC-19.07.4).

export type Channel = keyof ChannelSwitches;

export const CHANNELS: Channel[] = ['inApp', 'email', 'push'];

export interface DayGroup {
  key: string;
  label: string;
  items: Notification[];
}

function dayKey(date: Date): string {
  return `${date.getFullYear()}-${date.getMonth()}-${date.getDate()}`;
}

/** Groups the feed by local day, newest first: Today, Yesterday, then "Mon, Dec 7". */
export function groupByDay(items: readonly Notification[], now: Date = new Date()): DayGroup[] {
  const today = dayKey(now);
  const yesterday = dayKey(new Date(now.getFullYear(), now.getMonth(), now.getDate() - 1));
  const groups: DayGroup[] = [];
  for (const item of items) {
    const created = new Date(item.createdAt);
    const key = dayKey(created);
    let group = groups.find((candidate) => candidate.key === key);
    if (!group) {
      const label =
        key === today
          ? 'Today'
          : key === yesterday
            ? 'Yesterday'
            : created.toLocaleDateString('en-US', { weekday: 'short', month: 'short', day: 'numeric' });
      group = { key, label, items: [] };
      groups.push(group);
    }
    group.items.push(item);
  }
  return groups;
}

/** The badge of the bell: nothing at zero, "9+" above nine. */
export function badgeText(unread: number): string | null {
  if (unread <= 0) {
    return null;
  }
  return unread > 9 ? '9+' : String(unread);
}

/** Local time of an item: "14:05". */
export function timeOf(item: Notification): string {
  return new Date(item.createdAt).toLocaleTimeString('en-GB', { hour: '2-digit', minute: '2-digit' });
}

/** Links of notifications are paths of this app; anything else (a receipt of the provider) opens as is. */
export function isInternalLink(link: string | undefined): link is string {
  return typeof link === 'string' && link.startsWith('/') && !link.startsWith('//');
}

/** Groups of the matrix, in the order of the screen. */
export const TYPE_GROUPS: { key: string; types: NotificationType[] }[] = [
  { key: 'reminders', types: ['DAILY_REMINDER', 'STREAK_SAVER', 'REENGAGEMENT'] as NotificationType[] },
  {
    key: 'learning',
    types: [
      'WEEK_PUBLISHED',
      'WEEK_REBALANCED',
      'WEEKLY_REVIEW_READY',
      'EVALUATION_READY',
      'MOCK_EXAM_RESULT',
      'COMMENT_ADDED',
    ] as NotificationType[],
  },
  {
    key: 'tutoring',
    types: ['WEEK_AWAITING_APPROVAL', 'WEEK_AUTO_PUBLISHED', 'STUDENT_ENROLLED', 'STUDENT_LEFT'] as NotificationType[],
  },
  { key: 'billing', types: ['TRIAL_ENDING'] as NotificationType[] },
];

/** The groups that have at least one type the server listed for this user. */
export function visibleGroups(preferences: NotificationPreferences) {
  const listed = new Set(preferences.types.map((entry) => entry.type));
  return TYPE_GROUPS.map((group) => ({ ...group, types: group.types.filter((type) => listed.has(type)) })).filter(
    (group) => group.types.length > 0,
  );
}

export function switchesOf(preferences: NotificationPreferences, type: NotificationType): ChannelSwitches {
  return preferences.types.find((entry) => entry.type === type)?.channels ?? { email: true, push: true, inApp: true };
}

/** The request after one switch changed; everything else is sent as it is. */
export function withSwitch(
  preferences: NotificationPreferences,
  type: NotificationType,
  channel: Channel,
  on: boolean,
): NotificationPreferencesRequest {
  return {
    types: preferences.types.map((entry) =>
      entry.type === type ? { type, channels: { ...entry.channels, [channel]: on } } : entry,
    ),
    reminderTime: preferences.reminderTime,
    quietHours: preferences.quietHours,
  };
}

/** The request with new times; quiet hours of zero length switch them off, which the screen does not allow. */
export function withTimes(
  preferences: NotificationPreferences,
  reminderTime: string,
  quietStart: string,
  quietEnd: string,
): NotificationPreferencesRequest {
  return {
    types: preferences.types,
    reminderTime,
    quietHours: { start: quietStart, end: quietEnd },
  };
}

const HH_MM = /^([01]\d|2[0-3]):[0-5]\d$/;

export function timesError(reminderTime: string, quietStart: string, quietEnd: string): string | null {
  if (![reminderTime, quietStart, quietEnd].every((value) => HH_MM.test(value))) {
    return 'Use the 24-hour format, for example 07:30.';
  }
  if (quietStart === quietEnd) {
    return 'Quiet hours need a start and an end that differ.';
  }
  return null;
}

/** Whether a local time falls into the quiet hours (they may cross midnight), as the server decides it. */
export function inQuietHours(time: string, start: string, end: string): boolean {
  if (start === end) {
    return false;
  }
  return start < end ? time >= start && time < end : time >= start || time < end;
}
