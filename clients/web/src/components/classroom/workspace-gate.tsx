import { useQuery } from '@tanstack/react-query';
import { Link } from '@tanstack/react-router';
import type { ReactNode } from 'react';
import { useTranslation } from 'react-i18next';
import { tutorProfileQuery } from '@/api/classroom';
import { WorkspaceState, type TutorProfile } from '@/api/generated/classroom';
import { buttonClass } from '@/components/ui/button';
import { EmptyState } from '@/components/ui/empty-state';

/**
 * Without an active tutor plan the workspace shows only the plan choice (AC-22.01.2); the API refuses with
 * `TUTOR_WORKSPACE` anyway.
 */
export function WorkspaceGate({ children }: { children: (profile: TutorProfile) => ReactNode }) {
  const { t } = useTranslation();
  const profile = useQuery(tutorProfileQuery);
  if (profile.isPending) {
    return <div className="h-96 animate-pulse rounded-xl bg-surface-sunken" aria-busy="true" />;
  }
  if (profile.isError) {
    return <EmptyState title={t('errors.generic')} />;
  }
  if (profile.data.workspace.state !== WorkspaceState.Active) {
    return (
      <EmptyState
        title={t('classroom.workspace.inactiveTitle')}
        text={t(
          profile.data.workspace.state === WorkspaceState.Suspended
            ? 'classroom.workspace.suspended'
            : 'classroom.workspace.inactive',
        )}
        action={
          <Link to="/billing" className={buttonClass('primary')}>
            {t('classroom.workspace.choosePlan')}
          </Link>
        }
      />
    );
  }
  return <>{children(profile.data)}</>;
}
