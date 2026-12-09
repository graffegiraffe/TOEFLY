import { useQuery } from '@tanstack/react-query';
import { createFileRoute, notFound } from '@tanstack/react-router';
import { useState } from 'react';
import { useTranslation } from 'react-i18next';
import { myEnrollmentsQuery, useEndEnrollment } from '@/api/classroom';
import { JoinFlow } from '@/components/classroom/join-flow';
import { SettingsCard } from '@/components/settings/settings-ui';
import { Button } from '@/components/ui/button';
import { ConfirmDialog } from '@/components/writing/confirm-dialog';
import { isStudent, isTutor } from '@/lib/classroom';

export const Route = createFileRoute('/_auth/_app/settings/tutor')({
  beforeLoad: ({ context }) => {
    if (!isStudent(context.session.user.roles) || isTutor(context.session.user.roles)) {
      throw notFound();
    }
  },
  component: MyTutor,
});

/** Settings → My tutor: who sees what, joining by code and leaving at any time (US-22.03, US-26.01, US-26.02). */
function MyTutor() {
  const { t, i18n } = useTranslation();
  const enrollments = useQuery(myEnrollmentsQuery);
  const leave = useEndEnrollment();
  const [confirming, setConfirming] = useState(false);
  const active = enrollments.data?.find((enrollment) => enrollment.status === 'ACTIVE');
  const date = new Intl.DateTimeFormat(i18n.language, { dateStyle: 'medium' });

  if (enrollments.isPending) {
    return <div className="h-40 animate-pulse rounded-xl bg-surface-sunken" aria-busy="true" />;
  }
  if (!active) {
    return (
      <SettingsCard title={t('classroom.myTutor.none')} hint={t('classroom.myTutor.noneHint')}>
        <JoinFlow />
      </SettingsCard>
    );
  }
  return (
    <SettingsCard title={active.tutorName} hint={t('classroom.myTutor.since', { date: date.format(active.startedAt) })}>
      <div className="flex w-full flex-col gap-4">
        <div>
          <h3 className="text-caption font-semibold uppercase tracking-wide text-ink-muted">
            {t('classroom.join.sees')}
          </h3>
          <ul className="mt-2 flex flex-wrap gap-2">
            {active.scopes.map((scope) => (
              <li key={scope} className="rounded-full bg-accent-soft px-2.5 py-0.5 text-caption text-accent-on-soft">
                {t(`classroom.scope.${scope}`)}
              </li>
            ))}
          </ul>
          <p className="mt-2 text-caption text-ink-muted">{t('classroom.myTutor.neverSees')}</p>
        </div>
        <div className="flex items-center gap-3">
          <Button variant="destructive" onClick={() => setConfirming(true)} disabled={leave.isPending}>
            {t('classroom.myTutor.leave')}
          </Button>
          {leave.isError && <span className="text-body text-danger">{t('errors.generic')}</span>}
        </div>
      </div>
      <ConfirmDialog
        open={confirming}
        title={t('classroom.myTutor.leaveTitle', { name: active.tutorName })}
        text={t('classroom.myTutor.leaveText')}
        confirm={t('classroom.myTutor.leave')}
        cancel={t('classroom.cancel')}
        onCancel={() => setConfirming(false)}
        onConfirm={() => {
          setConfirming(false);
          leave.mutate(active.enrollmentId);
        }}
      />
    </SettingsCard>
  );
}
