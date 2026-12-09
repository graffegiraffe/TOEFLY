import { useNavigate } from '@tanstack/react-router';
import {
  Bell,
  BookOpenCheck,
  CalendarCheck,
  CircleAlert,
  ClipboardCheck,
  Flame,
  MessageSquare,
  Receipt,
  Sparkles,
  Trophy,
  UserMinus,
  UserPlus,
  type LucideIcon,
} from 'lucide-react';
import { useTranslation } from 'react-i18next';
import type { Notification } from '@/api/generated/notification';
import { useMarkRead } from '@/api/notifications';
import { cn } from '@/lib/cn';
import { groupByDay, isInternalLink, timeOf } from '@/lib/notifications';

const ICONS: Partial<Record<string, LucideIcon>> = {
  DAILY_REMINDER: Bell,
  STREAK_SAVER: Flame,
  REENGAGEMENT: Sparkles,
  WEEK_PUBLISHED: CalendarCheck,
  WEEK_REBALANCED: CalendarCheck,
  WEEKLY_REVIEW_READY: BookOpenCheck,
  EVALUATION_READY: ClipboardCheck,
  MOCK_EXAM_RESULT: Trophy,
  COMMENT_ADDED: MessageSquare,
  WEEK_AWAITING_APPROVAL: ClipboardCheck,
  WEEK_AUTO_PUBLISHED: CalendarCheck,
  STUDENT_ENROLLED: UserPlus,
  STUDENT_LEFT: UserMinus,
  PAYMENT_FAILED: CircleAlert,
  PAYMENT_RECEIPT: Receipt,
  TRIAL_ENDING: Receipt,
};

interface NotificationListProps {
  items: readonly Notification[];
  grouped?: boolean;
  onOpen?: () => void;
}

/** In-app notifications: type icon, text, time and the unread dot; opening one marks it read (docs/07 §5.18). */
export function NotificationList({ items, grouped = true, onOpen }: NotificationListProps) {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const markRead = useMarkRead();
  const open = (item: Notification) => {
    if (!item.read) {
      markRead.mutate(item.notificationId);
    }
    onOpen?.();
    if (isInternalLink(item.link)) {
      void navigate({ to: item.link });
    } else if (item.link) {
      window.open(item.link, '_blank', 'noopener');
    }
  };
  const row = (item: Notification) => {
    const Icon = ICONS[item.type] ?? Bell;
    return (
      <li key={item.notificationId}>
        <button
          type="button"
          onClick={() => open(item)}
          className={cn(
            'flex w-full items-start gap-3 rounded-xl px-3 py-2.5 text-left hover:bg-surface-sunken focus-visible:outline-2 focus-visible:outline-focus-ring',
            !item.read && 'bg-accent-soft/40',
          )}
          data-testid="notification"
        >
          <span className="mt-0.5 grid size-8 flex-none place-items-center rounded-full bg-accent-soft text-accent-on-soft">
            <Icon className="size-4" aria-hidden="true" />
          </span>
          <span className="min-w-0 flex-1">
            <span className={cn('block text-body text-ink', !item.read && 'font-semibold')}>{item.title}</span>
            {item.body && <span className="mt-0.5 block text-caption text-ink-muted">{item.body}</span>}
          </span>
          <span className="flex flex-none flex-col items-end gap-1.5">
            <time dateTime={new Date(item.createdAt).toISOString()} className="text-caption text-ink-muted">
              {timeOf(item)}
            </time>
            {!item.read && (
              <span className="size-2 rounded-full bg-brand-500">
                <span className="sr-only">{t('notifications.unread')}</span>
              </span>
            )}
          </span>
        </button>
      </li>
    );
  };
  if (!grouped) {
    return <ul className="flex flex-col gap-0.5">{items.map(row)}</ul>;
  }
  return (
    <div className="flex flex-col gap-5">
      {groupByDay(items).map((group) => (
        <section key={group.key} aria-label={group.label} className="flex flex-col gap-1">
          <h2 className="px-3 text-micro font-semibold uppercase tracking-[.06em] text-ink-muted">{group.label}</h2>
          <ul className="flex flex-col gap-0.5">{group.items.map(row)}</ul>
        </section>
      ))}
    </div>
  );
}
