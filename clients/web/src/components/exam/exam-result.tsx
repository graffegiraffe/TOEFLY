import { useQuery } from '@tanstack/react-query';
import { Link, Navigate } from '@tanstack/react-router';
import { ChevronLeft, Clock, TrendingUp } from 'lucide-react';
import { useTranslation } from 'react-i18next';
import { examResultQuery, examResultsQuery, examSessionQuery, ExamProblemError } from '@/api/mockexam';
import { buttonClass } from '@/components/ui/button';
import { Card } from '@/components/ui/card';
import { EmptyState } from '@/components/ui/empty-state';
import { Ring } from '@/components/writing/band-ring';
import { ringFraction } from '@/lib/band-estimate';
import { cn } from '@/lib/cn';
import { formatDelta, previousResult, resultView, type SectionRow } from '@/lib/exam';

const DATE = new Intl.DateTimeFormat('en-US', { month: 'short', day: 'numeric' });

/**
 * Result of a diagnostic (docs/07-ux-ui.md §5.4) or mock exam (§5.12, US-12.03): the overall band with CEFR and the
 * comparable 0–120, the four sections, the module Reading and Listening reached, PENDING sections while Writing and
 * Speaking are scored (polled), and the change against the previous result.
 */
export function ExamResultView({ sessionId }: { sessionId: string }) {
  const { t } = useTranslation();
  const result = useQuery(examResultQuery(sessionId));
  const history = useQuery(examResultsQuery());
  const notReady = result.error instanceof ExamProblemError && result.error.status === 409;
  const session = useQuery({ ...examSessionQuery(sessionId), enabled: notReady });

  if (result.isPending || (notReady && session.isPending)) {
    return <div className="h-96 animate-pulse rounded-xl bg-surface-sunken" aria-busy="true" />;
  }
  if (notReady && session.data?.status === 'IN_PROGRESS') {
    return session.data.kind === 'DIAGNOSTIC' ? (
      <Navigate to="/diagnostic/$sessionId" params={{ sessionId }} replace />
    ) : (
      <Navigate to="/exams/$sessionId" params={{ sessionId }} replace />
    );
  }
  if (notReady) {
    return (
      <EmptyState
        title={t('exam.result.abandoned')}
        action={
          <Link to={session.data?.kind === 'DIAGNOSTIC' ? '/diagnostic' : '/exams/start'} className={buttonClass()}>
            {t('exam.result.takeAgain')}
          </Link>
        }
      />
    );
  }
  if (result.isError || !result.data) {
    return <EmptyState title={t('exam.result.loadError')} />;
  }

  const data = result.data;
  const diagnostic = data.kind === 'DIAGNOSTIC';
  const previous = previousResult(data, history.data?.items ?? []);
  const view = resultView(data, previous);
  const date = data.completedAt ?? data.startedAt;
  const comparedKey =
    previous?.kind === data.kind
      ? diagnostic
        ? 'exam.result.comparedLastDiagnostic'
        : 'exam.result.compared'
      : 'exam.result.comparedDiagnostic';

  return (
    <div className="flex flex-col gap-6" data-testid="exam-result">
      {!diagnostic && (
        <Link
          to="/exams"
          className="inline-flex items-center gap-1 self-start text-caption font-semibold text-link hover:text-link-hover"
        >
          <ChevronLeft className="size-4" aria-hidden="true" />
          {t('exam.result.mockExams')}
        </Link>
      )}
      <h1 className="text-title-1 font-semibold tracking-tight text-ink">
        {diagnostic
          ? t('exam.result.diagnosticTitle')
          : t('exam.result.mockTitle', { date: date ? DATE.format(date) : '' })}
      </h1>

      <Card
        className="flex flex-wrap items-center gap-6"
        aria-label={t('exam.result.overall', { band: view.overallText })}
      >
        <div
          role="img"
          aria-label={
            view.overall === null
              ? t('exam.result.overallPendingLabel')
              : t('exam.result.overallLabel', { band: view.overallText })
          }
        >
          <Ring size={120} stroke={10} fraction={ringFraction(view.overall)} dashed={view.overall === null}>
            <span className="text-title-1 font-semibold tabular-nums text-ink">{view.overallText}</span>
          </Ring>
        </div>
        <div className="flex min-w-0 flex-1 flex-col gap-2">
          {view.overall === null ? (
            <p className="text-title-2 font-semibold text-ink" data-testid="result-overall">
              {t('exam.result.overall', { band: '' }).trim()} · {t('exam.result.pending')}
            </p>
          ) : (
            <p className="text-title-2 font-semibold text-ink" data-testid="result-overall">
              {[
                t('exam.result.overall', { band: view.overallText }),
                view.cefr && t('exam.result.cefr', { cefr: view.cefr }),
                view.comparable !== null && t('exam.result.comparable', { score: view.comparable }),
              ]
                .filter(Boolean)
                .join(' · ')}
            </p>
          )}
          <div className="flex flex-wrap items-center gap-2">
            <span className="rounded-full bg-accent-soft px-2 py-0.5 text-micro font-semibold text-accent-on-soft">
              {diagnostic ? t('exam.result.diagnosticEstimate') : t('exam.result.estimate')}
            </span>
            <span className="text-caption text-ink-muted">{t('exam.result.comparableNote')}</span>
          </div>
        </div>
      </Card>

      {view.pending && (
        <p
          role="status"
          className="flex items-start gap-2 rounded-lg border border-border bg-info-soft px-4 py-3 text-body text-ink"
          data-testid="result-scoring"
        >
          <Clock className="mt-0.5 size-4 flex-none" aria-hidden="true" />
          {t('exam.result.scoringHint')}
        </p>
      )}

      <ul className="grid grid-cols-1 gap-4 min-[420px]:grid-cols-2 lg:grid-cols-4">
        {view.sections.map((row) => (
          <SectionCard key={row.section} row={row} />
        ))}
      </ul>

      {view.delta !== null && previous && (
        <p className="flex items-center gap-2 text-body font-semibold text-ink" data-testid="result-compare">
          <TrendingUp className="size-4 text-brand-accent" aria-hidden="true" />
          {t(comparedKey, { delta: formatDelta(view.delta) })}
        </p>
      )}

      <div className="flex flex-wrap gap-2">
        {diagnostic ? (
          <Link to="/today" className={buttonClass()}>
            {t('exam.result.toPlan')}
          </Link>
        ) : (
          <Link to="/progress" className={buttonClass('ghost')}>
            {t('exam.result.toProgress')}
          </Link>
        )}
      </div>
    </div>
  );
}

function SectionCard({ row }: { row: SectionRow }) {
  const { t } = useTranslation();
  const name = t(`exam.section.${row.section}`);
  return (
    <li
      className="flex flex-col gap-2 rounded-xl border border-border bg-surface p-4 shadow-e1"
      data-testid={`result-section-${row.section}`}
    >
      <div className="flex items-center justify-between gap-2">
        <span className="text-caption font-semibold uppercase tracking-wide text-ink-muted">{name}</span>
        <div
          role="img"
          aria-label={
            row.band === null
              ? t('exam.result.sectionPendingLabel', { section: name })
              : t('exam.result.sectionLabel', { section: name, band: row.bandText })
          }
        >
          <Ring size={44} stroke={5} fraction={ringFraction(row.band)} dashed={row.band === null} />
        </div>
      </div>
      {row.state === 'scored' ? (
        <p className="flex items-baseline gap-2">
          <span className="text-title-2 font-semibold tabular-nums text-ink">{row.bandText}</span>
          {row.cefr && <span className="text-body font-semibold text-ink-muted">{row.cefr}</span>}
        </p>
      ) : (
        <p className={cn('text-body font-semibold', row.state === 'skipped' ? 'text-ink-muted' : 'text-warning')}>
          {row.state === 'skipped' ? t('exam.result.skipped') : t('exam.result.scoring')}
        </p>
      )}
      {row.raw && <p className="text-caption text-ink-muted">{t('exam.result.raw', { raw: row.raw })}</p>}
      {row.state === 'skipped' && <p className="text-caption text-ink-muted">{t('exam.result.needMoreData')}</p>}
      {row.level && <p className="text-caption text-ink-muted">{t(`exam.result.level.${row.level}`)}</p>}
    </li>
  );
}
