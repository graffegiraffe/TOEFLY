import { useQuery } from '@tanstack/react-query';
import { Link } from '@tanstack/react-router';
import { ChevronRight, ClipboardCheck } from 'lucide-react';
import { useTranslation } from 'react-i18next';
import { activeExamQuery, examResultsQuery } from '@/api/mockexam';
import { buttonClass } from '@/components/ui/button';
import { Card } from '@/components/ui/card';
import { EmptyState } from '@/components/ui/empty-state';
import { cefrOf, comparableScore, formatBand } from '@/lib/band';
import { examBase } from '@/lib/exam';

const DATE = new Intl.DateTimeFormat('en-US', { month: 'short', day: 'numeric', year: 'numeric' });

/**
 * Mock exams (docs/07-ux-ui.md §5.12): the session in progress, the results of mock exams and diagnostics with band,
 * CEFR and comparable 0–120, and the start of a new mock exam. The schedule of the plan stays on the week pages.
 */
export function ExamList() {
  const { t } = useTranslation();
  const active = useQuery(activeExamQuery);
  const results = useQuery(examResultsQuery());

  return (
    <div className="flex flex-col gap-6">
      <header className="flex flex-wrap items-end justify-between gap-4">
        <div className="flex flex-col gap-1">
          <h1 className="text-title-1 font-semibold tracking-tight text-ink">{t('exam.list.title')}</h1>
          <p className="text-body text-ink-muted">{t('exam.list.text')}</p>
        </div>
        <Link to="/exams/start" className={buttonClass()} data-testid="exam-start">
          {t('exam.list.start')}
        </Link>
      </header>

      {active.data && (
        <Card className="flex items-center gap-4">
          <span className="grid size-12 flex-none place-items-center rounded-xl bg-accent-soft text-accent-on-soft">
            <ClipboardCheck className="size-6" aria-hidden="true" />
          </span>
          <p className="flex-1 text-body font-semibold text-ink">
            {t('exam.list.inProgress', { kind: t(`exam.kind.${active.data.kind}`) })}
          </p>
          <Link
            to={active.data.kind === 'DIAGNOSTIC' ? '/diagnostic/$sessionId' : '/exams/$sessionId'}
            params={{ sessionId: active.data.sessionId }}
            className={buttonClass('secondary')}
          >
            {t('exam.list.continue')}
          </Link>
        </Card>
      )}

      <section className="flex flex-col gap-3" aria-labelledby="exam-results">
        <h2 id="exam-results" className="text-title-3 font-semibold text-ink">
          {t('exam.list.results')}
        </h2>
        {results.isPending ? (
          <div className="h-40 animate-pulse rounded-xl bg-surface-sunken" aria-busy="true" />
        ) : results.isError ? (
          <p role="alert" className="text-body text-danger">
            {t('exam.list.loadError')}
          </p>
        ) : results.data.items.length === 0 ? (
          <EmptyState title={t('exam.list.empty')} />
        ) : (
          <Card className="p-0">
            <ul>
              {results.data.items.map((result) => {
                const overall = result.overall ?? null;
                const finished = overall !== null && !result.provisional;
                return (
                  <li key={result.sessionId} className="border-b border-border last:border-b-0">
                    <Link
                      to={
                        examBase(result.kind) === '/diagnostic'
                          ? '/diagnostic/$sessionId/result'
                          : '/exams/$sessionId/result'
                      }
                      params={{ sessionId: result.sessionId }}
                      className="flex items-center gap-3 px-4 py-3 hover:bg-surface-sunken focus-visible:outline-2"
                      data-testid="exam-result-row"
                    >
                      <div className="min-w-0 flex-1">
                        <div className="font-semibold text-ink">
                          {t(`exam.kind.${result.kind}`)}
                          {result.completedAt && (
                            <span className="font-normal text-ink-muted"> · {DATE.format(result.completedAt)}</span>
                          )}
                        </div>
                        <div className="text-caption text-ink-muted">
                          {finished
                            ? t('exam.list.row', {
                                band: formatBand(overall),
                                cefr: cefrOf(overall),
                                score: comparableScore(overall),
                              })
                            : result.provisional
                              ? t('exam.list.rowPending')
                              : t('exam.list.rowNoOverall')}
                        </div>
                      </div>
                      <ChevronRight className="size-4 text-ink-muted" aria-hidden="true" />
                    </Link>
                  </li>
                );
              })}
            </ul>
          </Card>
        )}
      </section>
    </div>
  );
}
