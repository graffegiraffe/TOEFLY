import type { Page, Route } from '@playwright/test';
import { API } from './practice-stub';

/**
 * notification-service for the notification screens (docs/05-api-contracts.md §6.13): a feed of three in-app
 * notifications, the settings of a learner and one unsubscribe token. The service itself is covered by its component
 * tests (real Kafka, PostgreSQL and Mailpit).
 */
export interface NotificationStubState {
  read: string[];
  readAll: number;
  saved: unknown[];
  unsubscribed: boolean;
}

export const TOKEN = 'dXNlcjpXRUVLX1BVQkxJU0hFRA.c2lnbmF0dXJl';

const minutesAgo = (minutes: number) => new Date(Date.now() - minutes * 60_000).toISOString();

export async function stubNotifications(page: Page, roles: string[] = ['STUDENT']): Promise<NotificationStubState> {
  const state: NotificationStubState = { read: [], readAll: 0, saved: [], unsubscribed: false };
  let version = 0;
  let preferences = {
    types: [
      'DAILY_REMINDER',
      'STREAK_SAVER',
      'REENGAGEMENT',
      'WEEK_PUBLISHED',
      'WEEKLY_REVIEW_READY',
      'EVALUATION_READY',
      'MOCK_EXAM_RESULT',
      'COMMENT_ADDED',
      'WEEK_REBALANCED',
      'STUDENT_LEFT',
      'TRIAL_ENDING',
    ].map((type) => ({ type, channels: { email: true, push: true, inApp: true } })),
    reminderTime: '19:00',
    quietHours: { start: '23:00', end: '08:00' },
    timezone: 'Europe/Warsaw',
    hasPushDevice: false,
  };
  const items = () => [
    {
      notificationId: 'n1',
      type: 'EVALUATION_READY',
      title: 'Your email was checked: 4/5',
      body: 'Open the review to see the comments.',
      link: '/review/submissions/s1',
      createdAt: minutesAgo(5),
      read: state.readAll > 0 || state.read.includes('n1'),
    },
    {
      notificationId: 'n2',
      type: 'COMMENT_ADDED',
      title: 'Anna K. commented',
      body: 'Anna K. commented on the essay.',
      link: '/review/submissions/s1',
      createdAt: minutesAgo(40),
      read: state.readAll > 0 || state.read.includes('n2'),
    },
    {
      notificationId: 'n3',
      type: 'WEEK_PUBLISHED',
      title: 'Week 2 is ready',
      body: '12 tasks, about 180 min in total.',
      link: '/weeks/2',
      createdAt: minutesAgo(26 * 60),
      read: true,
    },
  ];

  const respond = (route: Route, body: unknown, status = 200, headers: Record<string, string> = {}) => {
    const request = route.request();
    return route.fulfill({
      status,
      contentType: status >= 400 ? 'application/problem+json' : 'application/json',
      body: body === null ? '' : JSON.stringify(body),
      headers: {
        'access-control-allow-origin': request.headers()['origin'] ?? '*',
        'access-control-allow-credentials': 'true',
        'access-control-allow-headers': '*',
        'access-control-allow-methods': '*',
        'access-control-expose-headers': 'ETag',
        ...headers,
      },
    });
  };

  await page.route(`${API}/**`, async (route) => {
    const request = route.request();
    const path = new URL(request.url()).pathname;
    const method = request.method();
    if (method === 'OPTIONS') return respond(route, {});
    if (path === '/auth/session') {
      return respond(route, { authenticated: true, user: { id: 'u1', roles, emailVerified: true }, csrfToken: 't' });
    }
    if (path === '/api/v1/me') {
      return respond(route, {
        id: 'u1',
        email: 'learner@toefly.test',
        displayName: 'Lea Learner',
        roles,
        onboardingStatus: 'COMPLETED',
        createdAt: '2026-11-01T10:00:00Z',
      });
    }
    if (path === '/api/v1/notifications' && method === 'GET') {
      const unreadOnly = new URL(request.url()).searchParams.get('unreadOnly') === 'true';
      const all = items();
      const list = unreadOnly ? all.filter((item) => !item.read) : all;
      const limit = Number(new URL(request.url()).searchParams.get('limit') ?? '20');
      return respond(route, {
        items: list.slice(0, limit),
        unreadCount: all.filter((item) => !item.read).length,
        page: { hasMore: false },
      });
    }
    const read = path.match(/^\/api\/v1\/notifications\/([^/]+)\/read$/);
    if (read && method === 'POST') {
      state.read.push(read[1]!);
      return respond(route, null, 204);
    }
    if (path === '/api/v1/notifications/read-all' && method === 'POST') {
      state.readAll += 1;
      return respond(route, null, 204);
    }
    if (path === '/api/v1/notification-preferences') {
      if (method === 'PUT') {
        if (request.headers()['if-match'] !== `"${version}"`) {
          return respond(route, { status: 412, code: 'PRECONDITION_FAILED', title: 'Precondition failed' }, 412);
        }
        const body = request.postDataJSON() as typeof preferences;
        state.saved.push(body);
        version += 1;
        preferences = { ...preferences, ...body, types: body.types };
      }
      return respond(route, preferences, 200, { etag: `"${version}"` });
    }
    if (path === `/api/v1/notification-unsubscriptions/${TOKEN}`) {
      if (method === 'POST') state.unsubscribed = true;
      return respond(route, { type: 'WEEK_PUBLISHED', unsubscribed: state.unsubscribed });
    }
    if (path.startsWith('/api/v1/notification-unsubscriptions/')) {
      return respond(route, { status: 404, code: 'NOT_FOUND', title: 'Not found' }, 404);
    }
    if (path === '/api/v1/review/submissions/s1' || path.startsWith('/api/v1/submissions')) {
      return respond(route, { status: 404, code: 'NOT_FOUND', title: 'Not found' }, 404);
    }
    return respond(route, { status: 404, code: 'NOT_FOUND', title: 'Not found' }, 404);
  });
  return state;
}
