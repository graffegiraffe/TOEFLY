import { useQuery } from '@tanstack/react-query';
import { createFileRoute } from '@tanstack/react-router';
import { useState } from 'react';
import { useTranslation } from 'react-i18next';
import type { NotificationPreferences, NotificationType } from '@/api/generated/notification';
import { notificationPreferencesQuery, useSaveNotificationPreferences } from '@/api/notifications';
import { inputClass, labelClass } from '@/components/settings/settings-ui';
import { Button } from '@/components/ui/button';
import { Card } from '@/components/ui/card';
import { cn } from '@/lib/cn';
import {
  CHANNELS,
  switchesOf,
  timesError,
  visibleGroups,
  withSwitch,
  withTimes,
  type Channel,
} from '@/lib/notifications';

export const Route = createFileRoute('/_auth/_app/settings/notifications')({
  component: NotificationSettings,
});

function NotificationSettings() {
  const { data } = useQuery(notificationPreferencesQuery);
  if (!data) {
    return null;
  }
  return <NotificationSettingsForm preferences={data.data} etag={data.etag} />;
}

function conflict(error: unknown): boolean {
  const status = (error as { response?: { status?: number } } | null)?.response?.status;
  return status === 412;
}

/**
 * Channels by type (switches save at once with "Saved"), the reminder time and the quiet hours (AC-19.07.1,
 * AC-19.07.2, docs/07 §5.19). Payment emails are not in the matrix: they always come.
 */
function NotificationSettingsForm({ preferences, etag }: { preferences: NotificationPreferences; etag: string }) {
  const { t } = useTranslation();
  const save = useSaveNotificationPreferences();
  const [reminder, setReminder] = useState(preferences.reminderTime);
  const [quietStart, setQuietStart] = useState(preferences.quietHours.start);
  const [quietEnd, setQuietEnd] = useState(preferences.quietHours.end);
  const [savedWhat, setSavedWhat] = useState<'matrix' | 'times' | null>(null);
  const dirty =
    reminder !== preferences.reminderTime ||
    quietStart !== preferences.quietHours.start ||
    quietEnd !== preferences.quietHours.end;
  const invalid = timesError(reminder, quietStart, quietEnd);

  const toggle = (type: NotificationType, channel: Channel, on: boolean) => {
    setSavedWhat(null);
    save.mutate(
      { request: withSwitch(preferences, type, channel, on), etag },
      { onSuccess: () => setSavedWhat('matrix') },
    );
  };
  const saveTimes = () => {
    setSavedWhat(null);
    save.mutate(
      { request: withTimes(preferences, reminder, quietStart, quietEnd), etag },
      { onSuccess: () => setSavedWhat('times') },
    );
  };
  const status = (which: 'matrix' | 'times') =>
    save.error && savedWhat === null ? (
      <p role="alert" className="text-body text-danger">
        {conflict(save.error) ? t('settings.conflict') : t('errors.generic')}
      </p>
    ) : (
      <p role="status" className="text-body text-ink-muted">
        {savedWhat === which ? t('notifications.settings.saved') : ''}
      </p>
    );

  return (
    <div className="flex flex-col gap-4">
      <Card className="flex flex-col gap-4">
        <div className="flex flex-col gap-1">
          <h2 className="text-title-3 font-semibold text-ink">{t('notifications.settings.channels')}</h2>
          <p className="text-caption text-ink-muted">{t('notifications.settings.channelsHint')}</p>
        </div>
        {visibleGroups(preferences).map((group) => (
          <table key={group.key} className="w-full border-collapse text-left">
            <caption className="pb-1 text-left text-micro font-semibold uppercase tracking-[.06em] text-ink-muted">
              {t(`notifications.settings.groups.${group.key}`)}
            </caption>
            <thead>
              <tr className="text-caption text-ink-muted">
                <th scope="col" className="py-1.5 font-medium">
                  <span className="sr-only">{t('notifications.settings.channels')}</span>
                </th>
                {CHANNELS.map((channel) => (
                  <th key={channel} scope="col" className="w-20 py-1.5 text-center font-medium">
                    {t(`notifications.settings.channel.${channel}`)}
                  </th>
                ))}
              </tr>
            </thead>
            <tbody>
              {group.types.map((type) => {
                const switches = switchesOf(preferences, type);
                return (
                  <tr key={type} className="border-t border-border">
                    <th scope="row" className="py-2.5 pr-3 text-body font-normal text-ink">
                      {t(`notifications.types.${type}`)}
                    </th>
                    {CHANNELS.map((channel) => (
                      <td key={channel} className="py-2.5 text-center">
                        <input
                          type="checkbox"
                          role="switch"
                          className="size-4 accent-[var(--primary)]"
                          checked={switches[channel]}
                          disabled={save.isPending}
                          aria-label={t('notifications.settings.switchLabel', {
                            channel: t(`notifications.settings.channel.${channel}`),
                            type: t(`notifications.types.${type}`),
                          })}
                          onChange={(event) => toggle(type, channel, event.target.checked)}
                        />
                      </td>
                    ))}
                  </tr>
                );
              })}
            </tbody>
          </table>
        ))}
        <p className="text-caption text-ink-muted">{t('notifications.settings.pushHint')}</p>
        {status('matrix')}
      </Card>

      <form
        className="flex flex-col gap-4"
        onSubmit={(event) => {
          event.preventDefault();
          saveTimes();
        }}
      >
        <Card className="flex flex-col gap-4">
          <h2 className="text-title-3 font-semibold text-ink">{t('notifications.settings.times')}</h2>
          <div className="flex flex-wrap gap-4">
            <label className={labelClass}>
              {t('notifications.settings.reminderTime')}
              <input
                type="time"
                className={cn(inputClass, 'w-36')}
                value={reminder}
                onChange={(event) => setReminder(event.target.value)}
              />
            </label>
            <label className={labelClass}>
              {t('notifications.settings.quietStart')}
              <input
                type="time"
                className={cn(inputClass, 'w-36')}
                value={quietStart}
                onChange={(event) => setQuietStart(event.target.value)}
              />
            </label>
            <label className={labelClass}>
              {t('notifications.settings.quietEnd')}
              <input
                type="time"
                className={cn(inputClass, 'w-36')}
                value={quietEnd}
                onChange={(event) => setQuietEnd(event.target.value)}
              />
            </label>
          </div>
          <p className="text-caption text-ink-muted">
            {t('notifications.settings.quietHint', { zone: preferences.timezone })}
          </p>
          {dirty && invalid && (
            <p role="alert" className="text-caption text-danger">
              {invalid}
            </p>
          )}
        </Card>
        <div className="flex items-center gap-3">
          <Button type="submit" disabled={!dirty || invalid !== null || save.isPending}>
            {t('settings.save')}
          </Button>
          {status('times')}
        </div>
      </form>
    </div>
  );
}
