import { useQuery } from '@tanstack/react-query';
import { createFileRoute, Link, notFound, useNavigate } from '@tanstack/react-router';
import { ArrowLeft } from 'lucide-react';
import { useState } from 'react';
import { useTranslation } from 'react-i18next';
import {
  pendingApprovalsQuery,
  studentQuery,
  studentSubmissionsQuery,
  studentWeeksQuery,
  useEndEnrollment,
} from '@/api/classroom';
import { WeekStatus } from '@/api/generated/planning';
import { AutoPublishCountdown } from '@/components/classroom/countdown';
import { WorkspaceGate } from '@/components/classroom/workspace-gate';
import { Button } from '@/components/ui/button';
import { Card } from '@/components/ui/card';
import { EmptyState } from '@/components/ui/empty-state';
import { ConfirmDialog } from '@/components/writing/confirm-dialog';
import { cn } from '@/lib/cn';
import { isTutor, problemFrom } from '@/lib/classroom';
import { isSpeakingType } from '@/lib/speaking';

export const Route = createFileRoute('/_auth/_app/tutor/students/$studentId/')({
  beforeLoad: ({ context }) => {
    if (!isTutor(context.session.user.roles)) {
      throw notFound();
    }
  },
  component: () => <WorkspaceGate>{() => <StudentCard />}</WorkspaceGate>,
});

type Tab = 'weeks' | 'submissions';

/** Student card (docs/07 §5.22, US-22.06): weeks with the draft timer, submissions, "Remove student". */
function StudentCard() {
  const { t, i18n } = useTranslation();
  const { studentId } = Route.useParams();
  const navigate = useNavigate();
  const student = useQuery(studentQuery(studentId));
  const remove = useEndEnrollment();
  const [tab, setTab] = useState<Tab>('weeks');
  const [confirming, setConfirming] = useState(false);

  if (student.isPending) {
    return <div className="h-96 animate-pulse rounded-xl bg-surface-sunken" aria-busy="true" />;
  }
  if (student.isError) {
    // A student who left or was never enrolled answers 403 (AC-22.06.5, AC-26.02.4).
    const forbidden = problemFrom(student.error)?.status === 403;
    return <EmptyState title={t(forbidden ? 'classroom.student.notYours' : 'errors.generic')} />;
  }
  const data = student.data;
  const date = new Intl.DateTimeFormat(i18n.language, { dateStyle: 'medium' });
  return (
    <div className="flex flex-col gap-6">
      <Link
        to="/tutor/students"
        className="inline-flex items-center gap-1 self-start text-caption font-semibold text-link hover:text-link-hover"
      >
        <ArrowLeft className="size-4" aria-hidden="true" />
        {t('nav.students')}
      </Link>
      <header className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <h1 className="text-title-1 font-semibold tracking-tight text-ink">{data.displayName}</h1>
          <p className="text-body text-ink-muted">
            {[data.email, t('classroom.student.since', { date: date.format(data.enrolledAt) })]
              .filter(Boolean)
              .join(' · ')}
          </p>
        </div>
        <Button variant="destructive" onClick={() => setConfirming(true)} disabled={remove.isPending}>
          {t('classroom.student.remove')}
        </Button>
      </header>
      <div className="flex gap-1" role="tablist" aria-label={t('classroom.student.tabs')}>
        {(['weeks', 'submissions'] as const).map((value) => (
          <button
            key={value}
            type="button"
            role="tab"
            aria-selected={tab === value}
            onClick={() => setTab(value)}
            className={cn(
              'rounded-[10px] px-3 py-1.5 text-caption font-semibold',
              tab === value ? 'bg-accent-soft text-accent-on-soft' : 'text-ink-muted hover:bg-surface-sunken',
            )}
          >
            {t(`classroom.student.tab.${value}`)}
          </button>
        ))}
      </div>
      {tab === 'weeks' ? <Weeks studentId={studentId} /> : <Submissions studentId={studentId} />}
      {remove.isError && <p className="text-body text-danger">{t('errors.generic')}</p>}
      <ConfirmDialog
        open={confirming}
        title={t('classroom.student.removeTitle', { name: data.displayName })}
        text={t('classroom.student.removeText')}
        confirm={t('classroom.student.remove')}
        cancel={t('classroom.cancel')}
        onCancel={() => setConfirming(false)}
        onConfirm={() => {
          setConfirming(false);
          remove.mutate(data.enrollmentId, { onSuccess: () => void navigate({ to: '/tutor/students' }) });
        }}
      />
    </div>
  );
}

function Weeks({ studentId }: { studentId: string }) {
  const { t, i18n } = useTranslation();
  const weeks = useQuery(studentWeeksQuery(studentId));
  const pending = useQuery(pendingApprovalsQuery);
  const date = new Intl.DateTimeFormat(i18n.language, { month: 'short', day: 'numeric' });
  if (weeks.isPending) {
    return <div className="h-40 animate-pulse rounded-xl bg-surface-sunken" aria-busy="true" />;
  }
  if (weeks.isError) {
    return <EmptyState title={t('errors.generic')} />;
  }
  if (weeks.data.length === 0) {
    return <EmptyState title={t('classroom.student.noWeeks')} />;
  }
  return (
    <Card className="p-0">
      <ul>
        {[...weeks.data]
          .sort((a, b) => a.weekNo - b.weekNo)
          .map((week) => {
            const draft = pending.data?.find((candidate) => candidate.weekId === week.weekId);
            return (
              <li key={week.weekId} className="border-b border-border last:border-b-0">
                <Link
                  to="/tutor/students/$studentId/weeks/$weekNumber"
                  params={{ studentId, weekNumber: String(week.weekNo) }}
                  className="flex flex-wrap items-center gap-3 px-4 py-3 hover:bg-surface-sunken"
                >
                  <span className="min-w-0 flex-1">
                    <span className="block font-semibold text-ink">
                      {t('weeks.weekTitle', { number: week.weekNo })}
                    </span>
                    <span className="text-caption text-ink-muted">
                      {date.format(week.startDate)} – {date.format(week.endDate)}
                      {week.progressPercent != null && ` · ${Math.round(week.progressPercent)}%`}
                    </span>
                  </span>
                  <span className="rounded-full bg-surface-sunken px-2 py-0.5 text-[11px] font-semibold text-ink-muted">
                    {t(`classroom.weekStatus.${week.status}`)}
                  </span>
                  {week.status === WeekStatus.AwaitingTutorApproval && draft && (
                    <AutoPublishCountdown deadline={draft.approvalDeadline} compact />
                  )}
                </Link>
              </li>
            );
          })}
      </ul>
    </Card>
  );
}

function Submissions({ studentId }: { studentId: string }) {
  const { t, i18n } = useTranslation();
  const submissions = useQuery(studentSubmissionsQuery(studentId));
  const date = new Intl.DateTimeFormat(i18n.language, { dateStyle: 'medium' });
  if (submissions.isPending) {
    return <div className="h-40 animate-pulse rounded-xl bg-surface-sunken" aria-busy="true" />;
  }
  if (submissions.isError) {
    return <EmptyState title={t('errors.generic')} />;
  }
  const writing = submissions.data.filter(
    (submission) => !isSpeakingType(submission.taskType) && submission.status !== 'DRAFT',
  );
  if (writing.length === 0) {
    return <EmptyState title={t('classroom.student.noSubmissions')} />;
  }
  return (
    <Card className="p-0">
      <ul>
        {writing.map((submission) => (
          <li key={submission.id} className="border-b border-border last:border-b-0">
            <Link
              to="/tutor/students/$studentId/submissions/$submissionId"
              params={{ studentId, submissionId: submission.id }}
              className="flex flex-wrap items-center gap-3 px-4 py-3 hover:bg-surface-sunken"
            >
              <span className="min-w-0 flex-1">
                <span className="block font-semibold text-ink">{t(`practice.taskType.${submission.taskType}`)}</span>
                <span className="text-caption text-ink-muted">
                  {date.format(submission.createdAt)} ·{' '}
                  {t('classroom.student.attempt', { number: submission.currentVersionNo })}
                </span>
              </span>
              {submission.latestScore != null && (
                <span className="font-semibold tabular-nums text-ink">{submission.latestScore.toFixed(1)}</span>
              )}
            </Link>
          </li>
        ))}
      </ul>
    </Card>
  );
}
