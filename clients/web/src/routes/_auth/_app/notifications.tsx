import { useInfiniteQuery } from '@tanstack/react-query';
import { createFileRoute } from '@tanstack/react-router';
import { useTranslation } from 'react-i18next';
import { api } from '@/api/client';
import { useMarkAllRead } from '@/api/notifications';
import { NotificationList } from '@/components/notifications/notification-list';
import { Button } from '@/components/ui/button';
import { Card } from '@/components/ui/card';
import { EmptyState } from '@/components/ui/empty-state';

export const Route = createFileRoute('/_auth/_app/notifications')({
  component: NotificationsPage,
});

/** Notifications center (docs/07 §5.18, US-19.08): in-app notifications of 90 days by day, newest first. */
function NotificationsPage() {
  const { t } = useTranslation();
  const markAll = useMarkAllRead();
  const feed = useInfiniteQuery({
    queryKey: ['notifications', 'feed', 'center'],
    queryFn: ({ pageParam }) => api.notifications.listNotifications({ limit: 30, cursor: pageParam }),
    initialPageParam: undefined as string | undefined,
    getNextPageParam: (page) => (page.page.hasMore ? page.page.nextCursor : undefined),
    retry: false,
  });
  const items = feed.data?.pages.flatMap((page) => page.items) ?? [];
  const unread = feed.data?.pages[0]?.unreadCount ?? 0;
  return (
    <div className="flex max-w-[760px] flex-col gap-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h1 className="text-title-1 font-semibold tracking-tight text-ink">{t('notifications.title')}</h1>
        {unread > 0 && (
          <Button variant="secondary" onClick={() => markAll.mutate()} disabled={markAll.isPending}>
            {t('notifications.markAllRead')}
          </Button>
        )}
      </div>
      <Card className="p-3">
        {feed.isError ? (
          <p role="alert" className="px-3 py-6 text-body text-ink-muted">
            {t('notifications.unavailable')}
          </p>
        ) : feed.isPending ? null : items.length === 0 ? (
          <EmptyState title={t('notifications.empty')} text={t('notifications.emptyText')} />
        ) : (
          <NotificationList items={items} />
        )}
        {feed.hasNextPage && (
          <div className="flex justify-center pt-2">
            <Button variant="ghost" onClick={() => void feed.fetchNextPage()} disabled={feed.isFetchingNextPage}>
              {t('notifications.loadMore')}
            </Button>
          </div>
        )}
      </Card>
    </div>
  );
}
