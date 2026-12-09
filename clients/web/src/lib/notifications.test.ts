import { describe, expect, it } from 'vitest';
import type { Notification, NotificationPreferences } from '@/api/generated/notification';
import {
  badgeText,
  groupByDay,
  inQuietHours,
  isInternalLink,
  switchesOf,
  timesError,
  visibleGroups,
  withSwitch,
  withTimes,
} from './notifications';

const item = (id: string, createdAt: string, read = false): Notification =>
  ({
    notificationId: id,
    type: 'WEEK_PUBLISHED',
    title: 'Week 2 is ready',
    body: '12 tasks',
    link: '/weeks/2',
    createdAt: new Date(createdAt),
    read,
  }) as Notification;

const preferences: NotificationPreferences = {
  types: [
    { type: 'DAILY_REMINDER', channels: { email: true, push: true, inApp: true } },
    { type: 'WEEK_PUBLISHED', channels: { email: false, push: true, inApp: true } },
  ] as NotificationPreferences['types'],
  reminderTime: '19:00',
  quietHours: { start: '23:00', end: '08:00' },
  timezone: 'Europe/Warsaw',
  hasPushDevice: false,
};

describe('US-19.08 notifications center', () => {
  it('AC-19.08.1 groups the feed by local day: Today, Yesterday, then the date', () => {
    const now = new Date(2026, 11, 10, 15, 0);
    const groups = groupByDay(
      [
        item('a', new Date(2026, 11, 10, 9, 0).toISOString()),
        item('b', new Date(2026, 11, 10, 8, 0).toISOString()),
        item('c', new Date(2026, 11, 9, 20, 0).toISOString()),
        item('d', new Date(2026, 11, 7, 10, 0).toISOString()),
      ],
      now,
    );
    expect(groups.map((group) => group.label)).toEqual(['Today', 'Yesterday', 'Mon, Dec 7']);
    expect(groups[0]?.items.map((entry) => entry.notificationId)).toEqual(['a', 'b']);
  });

  it('AC-19.08.1 the bell counts unread notifications, 9+ above nine, nothing at zero', () => {
    expect(badgeText(0)).toBeNull();
    expect(badgeText(3)).toBe('3');
    expect(badgeText(12)).toBe('9+');
  });

  it('AC-19.05.3 internal deep links open in the app, others (receipts) outside', () => {
    expect(isInternalLink('/weeks/2')).toBe(true);
    expect(isInternalLink('//evil.test')).toBe(false);
    expect(isInternalLink('https://pay.stripe.test/r/1')).toBe(false);
    expect(isInternalLink(undefined)).toBe(false);
  });
});

describe('AC-19.07.1 AC-19.07.2 notification settings', () => {
  it('lists only the groups with types the server allows for the roles', () => {
    expect(visibleGroups(preferences).map((group) => group.key)).toEqual(['reminders', 'learning']);
    expect(visibleGroups(preferences)[1]?.types).toEqual(['WEEK_PUBLISHED']);
  });

  it('changes one switch and keeps the rest of the request', () => {
    const request = withSwitch(preferences, 'DAILY_REMINDER' as never, 'email', false);
    expect(request.types[0]?.channels).toEqual({ email: false, push: true, inApp: true });
    expect(request.types[1]?.channels.email).toBe(false);
    expect(request.reminderTime).toBe('19:00');
    expect(switchesOf(preferences, 'WEEK_PUBLISHED' as never).email).toBe(false);
    expect(switchesOf(preferences, 'TRIAL_ENDING' as never)).toEqual({ email: true, push: true, inApp: true });
  });

  it('validates the times and builds the request', () => {
    expect(timesError('07:30', '22:00', '07:00')).toBeNull();
    expect(timesError('7:30', '22:00', '07:00')).toMatch(/24-hour/);
    expect(timesError('07:30', '22:00', '22:00')).toMatch(/differ/);
    expect(withTimes(preferences, '07:30', '22:00', '07:00')).toMatchObject({
      reminderTime: '07:30',
      quietHours: { start: '22:00', end: '07:00' },
    });
  });

  it('decides quiet hours like the server, also across midnight', () => {
    expect(inQuietHours('23:30', '23:00', '08:00')).toBe(true);
    expect(inQuietHours('07:59', '23:00', '08:00')).toBe(true);
    expect(inQuietHours('08:00', '23:00', '08:00')).toBe(false);
    expect(inQuietHours('14:00', '13:00', '15:00')).toBe(true);
    expect(inQuietHours('15:00', '13:00', '15:00')).toBe(false);
    expect(inQuietHours('10:00', '08:00', '08:00')).toBe(false);
  });
});
