import { useQuery } from '@tanstack/react-query';
import { Link } from '@tanstack/react-router';
import { Bell } from 'lucide-react';
import { useEffect, useId, useRef, useState, type CSSProperties } from 'react';
import { createPortal } from 'react-dom';
import { useTranslation } from 'react-i18next';
import { notificationsQuery, useMarkAllRead } from '@/api/notifications';
import { cn } from '@/lib/cn';
import { badgeText } from '@/lib/notifications';
import { NotificationList } from './notification-list';

/**
 * The bell at the bottom of the sidebar with the unread counter and a popover of the last 5 (docs/07 §4.2, §5.18).
 * Without notification-service it stays a plain link to the center.
 */
export function NotificationBell() {
  const { t } = useTranslation();
  const feed = useQuery(notificationsQuery(5));
  const markAll = useMarkAllRead();
  const [open, setOpen] = useState(false);
  const [place, setPlace] = useState<CSSProperties>({});
  const panelId = useId();
  const root = useRef<HTMLDivElement>(null);
  const panel = useRef<HTMLDivElement>(null);
  const unread = feed.data?.unreadCount ?? 0;
  const badge = badgeText(unread);

  useEffect(() => {
    if (!open) {
      return;
    }
    const close = (event: MouseEvent | KeyboardEvent) => {
      const target = event.target as Node;
      const outside = !root.current?.contains(target) && !panel.current?.contains(target);
      if (event instanceof KeyboardEvent ? event.key === 'Escape' : outside) {
        setOpen(false);
      }
    };
    document.addEventListener('mousedown', close);
    document.addEventListener('keydown', close);
    return () => {
      document.removeEventListener('mousedown', close);
      document.removeEventListener('keydown', close);
    };
  }, [open]);

  return (
    <div ref={root} className="relative">
      <button
        type="button"
        aria-expanded={open}
        aria-controls={panelId}
        onClick={(event) => {
          // The sidebar clips its children, so the popover is placed over the page next to the bell.
          const rect = event.currentTarget.getBoundingClientRect();
          setPlace({ left: rect.left, bottom: window.innerHeight - rect.top + 8 });
          setOpen((value) => !value);
        }}
        className="flex w-full items-center gap-2.5 rounded-[10px] px-2.5 py-2 text-[14px] font-medium leading-5 text-neutral-700 hover:bg-[var(--glass-item-active)] focus-visible:outline-2 focus-visible:outline-focus-ring dark:text-[#CFE0D5]"
        data-testid="notification-bell"
      >
        <Bell className="size-4 flex-none" aria-hidden="true" />
        <span className="flex-1 text-left">
          {t('nav.notifications')}
          {unread > 0 && <span className="sr-only">{t('notifications.unreadSuffix', { count: unread })}</span>}
        </span>
        {badge && (
          <span
            className="min-w-5 rounded-full bg-brand-700 px-1.5 text-center text-[12px] font-semibold leading-5 text-white"
            data-testid="notification-badge"
            aria-hidden="true"
          >
            {badge}
          </span>
        )}
      </button>
      {open &&
        createPortal(
          <div
            ref={panel}
            id={panelId}
            role="dialog"
            aria-label={t('notifications.recent')}
            style={place}
            className={cn(
              'fixed z-50 flex max-h-[70vh] w-[360px] flex-col gap-2 overflow-auto rounded-2xl border border-border bg-surface p-2 shadow-lg',
            )}
          >
            <div className="flex items-center justify-between px-2 pt-1">
              <h2 className="text-body font-semibold text-ink">{t('notifications.title')}</h2>
              {unread > 0 && (
                <button
                  type="button"
                  onClick={() => markAll.mutate()}
                  className="rounded-md px-2 py-1 text-caption font-semibold text-link hover:bg-surface-sunken"
                >
                  {t('notifications.markAllRead')}
                </button>
              )}
            </div>
            {feed.isError ? (
              <p className="px-3 py-4 text-caption text-ink-muted">{t('notifications.unavailable')}</p>
            ) : (feed.data?.items.length ?? 0) === 0 ? (
              <p className="px-3 py-4 text-caption text-ink-muted">{t('notifications.empty')}</p>
            ) : (
              <NotificationList items={feed.data?.items ?? []} grouped={false} onOpen={() => setOpen(false)} />
            )}
            <Link
              to="/notifications"
              onClick={() => setOpen(false)}
              className="rounded-lg px-3 py-2 text-center text-caption font-semibold text-link hover:bg-surface-sunken"
            >
              {t('notifications.seeAll')}
            </Link>
          </div>,
          document.body,
        )}
    </div>
  );
}
