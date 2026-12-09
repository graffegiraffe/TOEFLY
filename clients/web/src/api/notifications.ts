import { queryOptions, useMutation, useQueryClient } from '@tanstack/react-query';
import type { NotificationPreferences, NotificationPreferencesRequest } from './generated/notification';
import { api } from './client';

/** notification-service (docs/05 §6.13): the in-app feed, Settings → Notifications and the unsubscribe page. */

export interface VersionedPreferences {
  data: NotificationPreferences;
  etag: string;
}

/** The feed; the bell polls it once a minute while the tab is open. */
export const notificationsQuery = (limit = 20) =>
  queryOptions({
    queryKey: ['notifications', 'feed', limit],
    queryFn: () => api.notifications.listNotifications({ limit }),
    refetchInterval: 60_000,
    retry: false,
  });

export const notificationPreferencesQuery = queryOptions({
  queryKey: ['notifications', 'preferences'],
  queryFn: async (): Promise<VersionedPreferences> => {
    const response = await api.notificationPreferences.getNotificationPreferencesRaw();
    return { data: await response.value(), etag: response.raw.headers.get('ETag') ?? '' };
  },
});

export const unsubscriptionQuery = (token: string) =>
  queryOptions({
    queryKey: ['notifications', 'unsubscription', token],
    queryFn: () => api.unsubscribe.getUnsubscription({ token }),
    retry: false,
  });

export function useMarkRead() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (notificationId: string) => api.notifications.markNotificationRead({ notificationId }),
    onSuccess: () => client.invalidateQueries({ queryKey: ['notifications', 'feed'] }),
  });
}

export function useMarkAllRead() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: () => api.notifications.markAllNotificationsRead(),
    onSuccess: () => client.invalidateQueries({ queryKey: ['notifications', 'feed'] }),
  });
}

export function useSaveNotificationPreferences() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: async ({ request, etag }: { request: NotificationPreferencesRequest; etag: string }) => {
      const response = await api.notificationPreferences.putNotificationPreferencesRaw({
        ifMatch: etag,
        notificationPreferencesRequest: request,
      });
      return { data: await response.value(), etag: response.raw.headers.get('ETag') ?? '' };
    },
    onSuccess: (saved) => client.setQueryData(notificationPreferencesQuery.queryKey, saved),
  });
}

export function useUnsubscribe(token: string) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: () => api.unsubscribe.unsubscribe({ token }),
    onSuccess: (result) => client.setQueryData(unsubscriptionQuery(token).queryKey, result),
  });
}
