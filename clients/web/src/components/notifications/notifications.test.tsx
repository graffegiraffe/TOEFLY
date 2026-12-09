import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import type { ReactNode } from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import '@/i18n';
import type { Notification } from '@/api/generated/notification';

const navigate = vi.fn();
vi.mock('@tanstack/react-router', () => ({
  useNavigate: () => navigate,
  Link: ({ children, to }: { children: ReactNode; to: string }) => <a href={to}>{children}</a>,
}));

const markRead = vi.fn();
vi.mock('@/api/notifications', () => ({
  useMarkRead: () => ({ mutate: markRead }),
}));

import { NotificationList } from './notification-list';

const today = new Date();
const items: Notification[] = [
  {
    notificationId: 'n1',
    type: 'EVALUATION_READY',
    title: 'Your email was checked: 4/5',
    body: 'Open the review to see the comments.',
    link: '/review/submissions/s1',
    createdAt: today,
    read: false,
  } as Notification,
  {
    notificationId: 'n2',
    type: 'WEEK_PUBLISHED',
    title: 'Week 2 is ready',
    body: '12 tasks',
    link: '/weeks/2',
    createdAt: today,
    read: true,
  } as Notification,
];

function wrap(node: ReactNode) {
  return <QueryClientProvider client={new QueryClient()}>{node}</QueryClientProvider>;
}

afterEach(() => {
  navigate.mockReset();
  markRead.mockReset();
});

describe('docs/07 §5.18 notification list', () => {
  it('AC-19.08.1 shows the day, the texts and an unread mark only on unread items', () => {
    render(wrap(<NotificationList items={items} />));
    const day = screen.getByRole('region', { name: 'Today' });
    const rows = within(day).getAllByTestId('notification');
    expect(rows).toHaveLength(2);
    expect(rows[0]).toHaveTextContent('Your email was checked: 4/5');
    expect(within(rows[0]!).getByText('Unread')).toBeInTheDocument();
    expect(within(rows[1]!).queryByText('Unread')).not.toBeInTheDocument();
  });

  it('AC-19.05.3 opening an unread notification marks it read and follows its link', async () => {
    const onOpen = vi.fn();
    render(wrap(<NotificationList items={items} grouped={false} onOpen={onOpen} />));
    await userEvent.click(screen.getByText('Your email was checked: 4/5'));
    expect(markRead).toHaveBeenCalledWith('n1');
    expect(navigate).toHaveBeenCalledWith({ to: '/review/submissions/s1' });
    expect(onOpen).toHaveBeenCalled();
    await userEvent.click(screen.getByText('Week 2 is ready'));
    expect(markRead).toHaveBeenCalledTimes(1);
  });
});
