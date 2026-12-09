import { useQueries, useQuery } from '@tanstack/react-query';
import { Link } from '@tanstack/react-router';
import { AlertCircle, UserPlus } from 'lucide-react';
import { useState } from 'react';
import { useTranslation } from 'react-i18next';
import { pendingApprovalsQuery, studentsQuery, studentWeeksQuery } from '@/api/classroom';
import type { WeekSummary } from '@/api/generated/planning';
import { AutoPublishCountdown } from '@/components/classroom/countdown';
import { buttonClass } from '@/components/ui/button';
import { Card } from '@/components/ui/card';
import { EmptyState } from '@/components/ui/empty-state';
import { ProgressBar } from '@/components/ui/progress-bar';
import { cn } from '@/lib/cn';
import { dashboardRows, filterRows, type DashboardFilter } from '@/lib/classroom';

/** Tutor dashboard (docs/07 §5.21, US-22.05): seats, what needs attention, the students. */
export function Dashboard() {
  const { t } = useTranslation();
  const students = useQuery(studentsQuery);
  const pending = useQuery(pendingApprovalsQuery);
  const items = students.data?.items ?? [];
  const weeks = useQueries({ queries: items.map((student) => studentWeeksQuery(student.studentId)) });
  const [filter, setFilter] = useState<DashboardFilter>('ALL');

  if (students.isPending) {
    return <div className="h-96 animate-pulse rounded-xl bg-surface-sunken" aria-busy="true" />;
  }
  if (students.isError) {
    return <EmptyState title={t('errors.generic')} />;
  }
  const byStudent = new Map<string, WeekSummary[]>();
  items.forEach((student, index) => byStudent.set(student.studentId, weeks[index]?.data ?? []));
  const drafts = pending.data ?? [];
  const rows = filterRows(dashboardRows(items, byStudent, drafts), filter);
  return (
    <div className="flex flex-col gap-6">
      <header className="flex flex-wrap items-center justify-between gap-3">
        <h1 className="text-title-1 font-semibold tracking-tight text-ink">
          {t('classroom.dashboard.title', { used: students.data.seatsUsed, limit: students.data.seatLimit })}
        </h1>
        <Link to="/tutor/invitations" className={buttonClass('primary')}>
          <UserPlus className="size-4" aria-hidden="true" />
          {t('classroom.dashboard.invite')}
        </Link>
      </header>
      {items.length === 0 ? (
        <Card>
          <EmptyState
            title={t('classroom.dashboard.emptyTitle')}
            text={t('classroom.dashboard.emptyText')}
            action={
              <Link to="/tutor/invitations" className={buttonClass('primary')}>
                {t('classroom.dashboard.inviteStudents')}
              </Link>
            }
          />
        </Card>
      ) : (
        <>
          {drafts.length > 0 && (
            <div className="flex flex-wrap items-center gap-2" aria-label={t('classroom.dashboard.attention')}>
              <span className="text-caption font-semibold text-ink-muted">{t('classroom.dashboard.attention')}:</span>
              {drafts.map((draft) => {
                const name = items.find((student) => student.studentId === draft.studentId)?.displayName ?? '';
                return (
                  <Link
                    key={draft.weekId}
                    to="/tutor/students/$studentId/weeks/$weekNumber"
                    params={{ studentId: draft.studentId, weekNumber: String(draft.weekNo) }}
                    className="inline-flex items-center gap-2 rounded-full bg-warning-soft px-3 py-1 text-caption font-semibold text-warning hover:opacity-90"
                  >
                    <AlertCircle className="size-4" aria-hidden="true" />
                    {t('classroom.dashboard.approveChip', { name, week: draft.weekNo })}
                    <AutoPublishCountdown deadline={draft.approvalDeadline} compact />
                  </Link>
                );
              })}
            </div>
          )}
          <div className="flex gap-1" role="group" aria-label={t('classroom.dashboard.filter')}>
            {(['ALL', 'AWAITING'] as const).map((value) => (
              <button
                key={value}
                type="button"
                aria-pressed={filter === value}
                onClick={() => setFilter(value)}
                className={cn(
                  'rounded-[10px] px-3 py-1.5 text-caption font-semibold',
                  filter === value ? 'bg-accent-soft text-accent-on-soft' : 'text-ink-muted hover:bg-surface-sunken',
                )}
              >
                {t(`classroom.dashboard.filters.${value}`)}
              </button>
            ))}
          </div>
          <Card className="overflow-x-auto p-0">
            <table className="w-full text-left text-body">
              <thead className="border-b border-border text-caption text-ink-muted">
                <tr>
                  <th className="px-4 py-2 font-semibold">{t('classroom.dashboard.name')}</th>
                  <th className="px-4 py-2 font-semibold">{t('classroom.dashboard.week')}</th>
                  <th className="px-4 py-2 font-semibold">{t('classroom.dashboard.progress')}</th>
                  <th className="px-4 py-2 font-semibold">{t('classroom.dashboard.flags')}</th>
                </tr>
              </thead>
              <tbody>
                {rows.map((row) => (
                  <tr key={row.studentId} className="border-b border-border last:border-b-0 hover:bg-surface-sunken">
                    <td className="px-4 py-3">
                      <Link
                        to="/tutor/students/$studentId"
                        params={{ studentId: row.studentId }}
                        className="font-semibold text-link hover:text-link-hover"
                      >
                        {row.displayName}
                      </Link>
                      {row.email && <div className="text-caption text-ink-muted">{row.email}</div>}
                    </td>
                    <td className="px-4 py-3 tabular-nums">{row.current ? row.current.weekNo : '—'}</td>
                    <td className="w-48 px-4 py-3">
                      {row.current?.progressPercent != null ? (
                        <div className="flex items-center gap-2">
                          <ProgressBar value={row.current.progressPercent} label={t('classroom.dashboard.progress')} />
                          <span className="text-caption tabular-nums text-ink-muted">
                            {Math.round(row.current.progressPercent)}%
                          </span>
                        </div>
                      ) : (
                        '—'
                      )}
                    </td>
                    <td className="px-4 py-3">
                      {row.draft && (
                        <span className="inline-flex flex-wrap items-center gap-1 text-caption text-warning">
                          {t('classroom.dashboard.draftFlag')}
                          <AutoPublishCountdown deadline={row.draft.approvalDeadline} compact />
                        </span>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
            {rows.length === 0 && <p className="p-4 text-body text-ink-muted">{t('classroom.dashboard.noMatch')}</p>}
          </Card>
        </>
      )}
    </div>
  );
}
