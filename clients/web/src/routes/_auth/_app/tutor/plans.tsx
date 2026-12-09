import { useQuery } from '@tanstack/react-query';
import { createFileRoute, Link, notFound } from '@tanstack/react-router';
import { useTranslation } from 'react-i18next';
import { pendingApprovalsQuery, studentsQuery } from '@/api/classroom';
import { AutoPublishCountdown } from '@/components/classroom/countdown';
import { WorkspaceGate } from '@/components/classroom/workspace-gate';
import { Card } from '@/components/ui/card';
import { EmptyState } from '@/components/ui/empty-state';
import { isTutor } from '@/lib/classroom';

export const Route = createFileRoute('/_auth/_app/tutor/plans')({
  beforeLoad: ({ context }) => {
    if (!isTutor(context.session.user.roles)) {
      throw notFound();
    }
  },
  component: () => <WorkspaceGate>{() => <WeekDrafts />}</WorkspaceGate>,
});

/** "Week drafts": drafts of all students with the time left, soonest first (AC-23.02.1). */
function WeekDrafts() {
  const { t } = useTranslation();
  const pending = useQuery(pendingApprovalsQuery);
  const students = useQuery(studentsQuery);
  const nameOf = (studentId: string, fallback?: string) =>
    fallback ?? students.data?.items.find((student) => student.studentId === studentId)?.displayName ?? '';
  return (
    <div className="flex flex-col gap-6">
      <h1 className="text-title-1 font-semibold tracking-tight text-ink">{t('nav.weekDrafts')}</h1>
      {pending.isPending && <div className="h-40 animate-pulse rounded-xl bg-surface-sunken" aria-busy="true" />}
      {pending.isError && <EmptyState title={t('errors.generic')} />}
      {pending.data?.length === 0 && <EmptyState title={t('classroom.drafts.empty')} />}
      {pending.data && pending.data.length > 0 && (
        <Card className="p-0">
          <ul>
            {[...pending.data]
              .sort((a, b) => a.approvalDeadline.getTime() - b.approvalDeadline.getTime())
              .map((draft) => (
                <li key={draft.weekId} className="border-b border-border last:border-b-0">
                  <Link
                    to="/tutor/students/$studentId/weeks/$weekNumber"
                    params={{ studentId: draft.studentId, weekNumber: String(draft.weekNo) }}
                    className="flex flex-wrap items-center gap-3 px-4 py-3 hover:bg-surface-sunken"
                  >
                    <span className="min-w-0 flex-1">
                      <span className="block font-semibold text-ink">
                        {t('classroom.drafts.row', {
                          name: nameOf(draft.studentId, draft.studentName),
                          week: draft.weekNo,
                        })}
                      </span>
                      <span className="text-caption text-ink-muted">
                        {t('classroom.drafts.tasks', { count: draft.taskCount })}
                      </span>
                    </span>
                    <AutoPublishCountdown deadline={draft.approvalDeadline} />
                  </Link>
                </li>
              ))}
          </ul>
        </Card>
      )}
    </div>
  );
}
