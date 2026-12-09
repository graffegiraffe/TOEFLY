import { expect, test } from '@playwright/test';
import { expectNoSeriousViolations } from './flows';
import { stubNotifications, TOKEN } from './notifications-stub';

// The notification screens run against a stubbed notification-service (e2e/notifications-stub.ts), so only
// `pnpm dev` is needed; delivery by email, quiet hours and the limits are covered by NotificationComponentIT.

test.describe('EP-19 notifications on the web', () => {
  test('US-19.08 the bell counts unread, the popover and the center mark them read', async ({ page }) => {
    const state = await stubNotifications(page);
    await page.goto('/settings/appearance');

    const bell = page.getByTestId('notification-bell');
    await expect(bell).toHaveAccessibleName('Notifications (2 unread)');
    await expect(page.getByTestId('notification-badge')).toHaveText('2');
    await bell.click();
    const popover = page.getByRole('dialog', { name: 'Recent notifications' });
    await expect(popover.getByTestId('notification')).toHaveCount(3);
    await expectNoSeriousViolations(page);
    await popover.getByRole('link', { name: 'See all notifications' }).click();

    await expect(page).toHaveURL(/\/notifications$/);
    await expect(page.getByRole('heading', { name: 'Notifications', level: 1 })).toBeVisible();
    await expect(page.getByRole('region', { name: 'Today' }).getByTestId('notification')).toHaveCount(2);
    await expect(page.getByRole('region', { name: 'Yesterday' })).toContainText('Week 2 is ready');
    await expectNoSeriousViolations(page);
    await page.emulateMedia({ colorScheme: 'dark' });
    await expectNoSeriousViolations(page);
    await page.emulateMedia({ colorScheme: 'light' });

    await page.getByRole('button', { name: 'Mark all as read' }).click();
    await expect(page.getByTestId('notification-badge')).toHaveCount(0);
    expect(state.readAll).toBe(1);
    await expect(page.getByRole('button', { name: 'Mark all as read' })).toHaveCount(0);
  });

  test('AC-19.05.3 opening a notification marks it read and follows its link', async ({ page }) => {
    const state = await stubNotifications(page);
    await page.goto('/notifications');
    await page.getByText('Anna K. commented', { exact: true }).click();
    await expect(page).toHaveURL(/\/review\/submissions\/s1$/);
    expect(state.read).toEqual(['n2']);
  });

  test('AC-19.07.1 AC-19.07.2 settings switch a channel at once and save the reminder and quiet hours', async ({
    page,
  }) => {
    const state = await stubNotifications(page);
    await page.goto('/settings/notifications');
    await expect(page.getByRole('link', { name: 'Notifications', exact: true })).toHaveAttribute(
      'aria-current',
      'page',
    );
    await expect(page.getByRole('table', { name: 'Reminders' })).toBeVisible();
    await expect(page.getByRole('table', { name: 'Tutoring' })).toBeVisible();
    await expect(page.getByText('Week drafts to approve')).toHaveCount(0);
    await expectNoSeriousViolations(page);

    const email = page.getByRole('switch', { name: 'Email: A new week is ready' });
    await expect(email).toBeChecked();
    await email.uncheck();
    await expect(page.getByRole('status').filter({ hasText: 'Saved' })).toBeVisible();
    await expect(email).not.toBeChecked();
    expect(state.saved).toHaveLength(1);

    const save = page.getByRole('button', { name: 'Save changes' });
    await expect(save).toBeDisabled();
    await page.getByLabel('Quiet hours from').fill('22:00');
    await page.getByLabel('Quiet hours until').fill('22:00');
    await expect(page.getByRole('alert')).toContainText('differ');
    await expect(save).toBeDisabled();
    await page.getByLabel('Quiet hours until').fill('07:00');
    await page.getByLabel('Daily reminder at').fill('07:30');
    await save.click();
    await expect(page.getByRole('status').filter({ hasText: 'Saved' })).toBeVisible();
    expect(state.saved.at(-1)).toMatchObject({ reminderTime: '07:30', quietHours: { start: '22:00', end: '07:00' } });
    await page.emulateMedia({ colorScheme: 'dark' });
    await expectNoSeriousViolations(page);
  });

  test('a tutor also gets the tutoring types', async ({ page }) => {
    await stubNotifications(page, ['STUDENT', 'TUTOR']);
    await page.goto('/settings/notifications');
    await expect(page.getByRole('table', { name: 'Tutoring' })).toBeVisible();
  });

  test('AC-19.07.4 the unsubscribe link works without signing in', async ({ page }) => {
    const state = await stubNotifications(page);
    await page.goto(`/unsubscribe/${TOKEN}`);
    await expect(page.getByText('Stop emails about “A new week is ready”?')).toBeVisible();
    await expectNoSeriousViolations(page);
    await page.getByRole('button', { name: 'Unsubscribe' }).click();
    await expect(page.getByRole('status')).toHaveText('You won’t get emails about “A new week is ready” any more.');
    expect(state.unsubscribed).toBe(true);
    await page.emulateMedia({ colorScheme: 'dark' });
    await expectNoSeriousViolations(page);

    await page.goto('/unsubscribe/forged.token-value-xx');
    await expect(page.getByRole('alert')).toHaveText('This unsubscribe link is not valid.');
  });
});
