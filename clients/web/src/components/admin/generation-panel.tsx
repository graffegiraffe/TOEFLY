import { useInfiniteQuery, useQuery } from '@tanstack/react-query';
import { useEffect, useRef, useState, type FormEvent, type ReactNode } from 'react';
import { useTranslation } from 'react-i18next';
import {
  generationJobQuery,
  generationJobsQuery,
  useRequestGeneration,
  useRetryGenerationJob,
  validationReportQuery,
} from '@/api/factory';
import {
  Cefr,
  GenerationJobStatus,
  GenerationPriority,
  TaskType,
  type GenerationJobSummary,
  type GenerationSlot,
} from '@/api/generated/contentfactory';
import { Button } from '@/components/ui/button';
import { EmptyState } from '@/components/ui/empty-state';
import { humanize } from '@/lib/admin-content';
import {
  canRetry,
  jobTone,
  newRequestKey,
  percent,
  reviewReasons,
  solverLines,
  violations,
} from '@/lib/admin-generation';
import { cn } from '@/lib/cn';
import { ItemSetDialog } from './item-set-dialog';

const fieldClass =
  'h-10 rounded-lg border border-border bg-surface px-3 text-body text-ink focus-visible:outline-2 focus-visible:outline-focus-ring';

/**
 * Generation jobs of content-factory (docs/05 §6.3, docs/12 stage 9 decision 14): a manual request, the jobs with
 * their stage, the slots of a job and the validation report of every attempt. Generated sets are approved in the
 * Item sets tab like any set in review.
 */
export function GenerationPanel() {
  const { t } = useTranslation();
  const [status, setStatus] = useState<GenerationJobStatus | undefined>();
  const [viewing, setViewing] = useState<string | null>(null);
  const query = useInfiniteQuery(generationJobsQuery(status));
  const rows = query.data?.pages.flatMap((page) => page.items) ?? [];

  return (
    <div className="flex flex-col gap-6">
      <RequestForm />
      <div className="flex flex-wrap items-end gap-3">
        <label className="flex flex-col gap-1 text-caption font-semibold">
          {t('admin.filters.status')}
          <select
            className={fieldClass}
            value={status ?? ''}
            onChange={(e) => setStatus((e.target.value || undefined) as GenerationJobStatus | undefined)}
          >
            <option value="">{t('admin.filters.all')}</option>
            {Object.values(GenerationJobStatus).map((value) => (
              <option key={value} value={value}>
                {humanize(value)}
              </option>
            ))}
          </select>
        </label>
      </div>
      {query.isError && (
        <p role="alert" className="text-danger">
          {t('admin.error')}
        </p>
      )}
      {!query.isPending && rows.length === 0 ? (
        <EmptyState title={t('admin.generation.empty')} />
      ) : (
        <div className="overflow-x-auto rounded-xl border border-border">
          <table className="w-full min-w-[760px] border-collapse text-left text-caption">
            <caption className="sr-only">{t('admin.tabs.generation')}</caption>
            <thead className="bg-surface-sunken text-ink-muted">
              <tr>
                {(['type', 'status', 'sets', 'origin', 'requested', 'actions'] as const).map((column) => (
                  <th key={column} scope="col" className="px-3 py-2 font-semibold">
                    {t(`admin.generation.columns.${column}`)}
                  </th>
                ))}
              </tr>
            </thead>
            <tbody>
              {rows.map((job) => (
                <JobRow key={job.jobId} job={job} onView={() => setViewing(job.jobId)} />
              ))}
            </tbody>
          </table>
        </div>
      )}
      {query.hasNextPage && (
        <div className="flex justify-center">
          <Button variant="secondary" onClick={() => void query.fetchNextPage()} disabled={query.isFetchingNextPage}>
            {t('admin.loadMore')}
          </Button>
        </div>
      )}
      <JobDialog jobId={viewing} onClose={() => setViewing(null)} />
    </div>
  );
}

function RequestForm() {
  const { t } = useTranslation();
  const request = useRequestGeneration();
  const [taskType, setTaskType] = useState<TaskType>(TaskType.ListenAcademicTalk);
  const [count, setCount] = useState(1);
  const [cefr, setCefr] = useState<Cefr | ''>('');
  const [topicArea, setTopicArea] = useState('');
  const [urgent, setUrgent] = useState(true);

  const submit = (event: FormEvent) => {
    event.preventDefault();
    request.mutate({
      key: newRequestKey(),
      request: {
        taskType,
        count,
        targetCefr: cefr || null,
        topicArea: topicArea.trim() || null,
        priority: urgent ? GenerationPriority.Urgent : GenerationPriority.Nightly,
      },
    });
  };

  return (
    <form
      onSubmit={submit}
      aria-labelledby="generation-request-title"
      className="flex flex-col gap-3 rounded-xl border border-border bg-surface p-4"
    >
      <h2 id="generation-request-title" className="text-body font-semibold">
        {t('admin.generation.requestTitle')}
      </h2>
      <p className="text-caption text-ink-muted">{t('admin.generation.requestHint')}</p>
      <div className="flex flex-wrap items-end gap-3">
        <label className="flex flex-col gap-1 text-caption font-semibold">
          {t('admin.filters.taskType')}
          <select className={fieldClass} value={taskType} onChange={(e) => setTaskType(e.target.value as TaskType)}>
            {Object.values(TaskType).map((type) => (
              <option key={type} value={type}>
                {humanize(type)}
              </option>
            ))}
          </select>
        </label>
        <label className="flex w-24 flex-col gap-1 text-caption font-semibold">
          {t('admin.generation.count')}
          <input
            type="number"
            min={1}
            max={10}
            className={fieldClass}
            value={count}
            onChange={(e) => setCount(Math.max(1, Math.min(10, Number(e.target.value) || 1)))}
          />
        </label>
        <label className="flex flex-col gap-1 text-caption font-semibold">
          {t('admin.generation.cefr')}
          <select className={fieldClass} value={cefr} onChange={(e) => setCefr(e.target.value as Cefr | '')}>
            <option value="">{t('admin.generation.anyLevel')}</option>
            {Object.values(Cefr).map((level) => (
              <option key={level} value={level}>
                {level}
              </option>
            ))}
          </select>
        </label>
        <label className="flex min-w-[220px] flex-1 flex-col gap-1 text-caption font-semibold">
          {t('admin.generation.topicArea')}
          <input
            className={fieldClass}
            maxLength={120}
            value={topicArea}
            placeholder={t('admin.generation.topicPlaceholder')}
            onChange={(e) => setTopicArea(e.target.value)}
          />
        </label>
        <label className="flex items-center gap-2 pb-2 text-caption">
          <input type="checkbox" checked={urgent} onChange={(e) => setUrgent(e.target.checked)} />
          {t('admin.generation.urgent')}
        </label>
        <Button type="submit" disabled={request.isPending}>
          {t('admin.generation.generate')}
        </Button>
      </div>
      <div aria-live="polite" className="text-caption">
        {request.isSuccess && <p className="text-ink">{t('admin.generation.accepted')}</p>}
        {request.isError && (
          <p role="alert" className="text-danger">
            {t('admin.error')}
          </p>
        )}
      </div>
    </form>
  );
}

const TONE_CLASS: Record<string, string> = {
  done: 'border-transparent bg-accent-soft text-accent-on-soft',
  partial: 'border-warning bg-surface-sunken text-ink',
  failed: 'border-danger bg-surface-sunken text-danger',
  running: 'border-border bg-surface-sunken text-ink-muted',
};

/** The stage of a job as text plus colour (colour alone never carries the meaning). */
export function JobStatusBadge({ status }: { status: GenerationJobStatus }) {
  const { t } = useTranslation();
  const tone = jobTone(status);
  return (
    <span
      className={cn(
        'inline-flex items-center rounded-full border px-2 py-0.5 text-micro font-semibold',
        TONE_CLASS[tone],
      )}
    >
      {tone === 'running' ? t('admin.generation.inStage', { stage: humanize(status) }) : humanize(status)}
    </span>
  );
}

function JobRow({ job, onView }: { job: GenerationJobSummary; onView: () => void }) {
  const { t } = useTranslation();
  const retry = useRetryGenerationJob();
  return (
    <tr className="border-t border-border align-top">
      <td className="px-3 py-2">
        <div className="font-semibold text-ink">{humanize(job.taskType)}</div>
        <div className="text-ink-muted">
          {job.targetCefr ?? '—'} · b {job.targetB.toFixed(2)}
          {job.topicArea ? ` · ${job.topicArea}` : ''}
        </div>
      </td>
      <td className="px-3 py-2">
        <JobStatusBadge status={job.status} />
        {job.lastError && <p className="mt-1 line-clamp-2 max-w-[320px] text-ink-muted">{job.lastError}</p>}
      </td>
      <td className="px-3 py-2">{t('admin.generation.published', { published: job.published, count: job.count })}</td>
      <td className="px-3 py-2">{humanize(job.origin)}</td>
      <td className="px-3 py-2">{job.createdAt.toLocaleString()}</td>
      <td className="px-3 py-2">
        <div className="flex flex-wrap gap-2">
          <Button variant="ghost" className="h-8 px-3 text-caption" onClick={onView}>
            {t('admin.action.view')}
          </Button>
          {canRetry(job.status) && (
            <Button
              variant="secondary"
              className="h-8 px-3 text-caption"
              disabled={retry.isPending}
              onClick={() => retry.mutate(job.jobId)}
            >
              {t('admin.generation.retry')}
            </Button>
          )}
        </div>
        {retry.isError && (
          <p role="alert" className="mt-1 text-danger">
            {t('admin.error')}
          </p>
        )}
      </td>
    </tr>
  );
}

function Modal({
  open,
  onClose,
  labelledBy,
  children,
}: {
  open: boolean;
  onClose: () => void;
  labelledBy: string;
  children: ReactNode;
}) {
  const ref = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    const dialog = ref.current;
    if (!dialog || typeof dialog.showModal !== 'function') {
      return;
    }
    if (open && !dialog.open) {
      dialog.showModal();
    } else if (!open && dialog.open) {
      dialog.close();
    }
  }, [open]);
  return (
    <dialog
      ref={ref}
      onClose={onClose}
      aria-labelledby={labelledBy}
      className="m-auto w-[min(920px,94vw)] rounded-xl border border-border bg-surface p-0 text-ink shadow-e1 backdrop:bg-black/40"
    >
      {open && <div className="flex max-h-[85vh] flex-col gap-4 overflow-auto p-6">{children}</div>}
    </dialog>
  );
}

function JobDialog({ jobId, onClose }: { jobId: string | null; onClose: () => void }) {
  const { t } = useTranslation();
  const { data } = useQuery({ ...generationJobQuery(jobId ?? ''), enabled: jobId !== null });
  const [report, setReport] = useState<string | null>(null);
  const [itemSet, setItemSet] = useState<string | null>(null);
  return (
    <>
      <Modal open={jobId !== null && !report && !itemSet} onClose={onClose} labelledBy="generation-job-title">
        {data && (
          <>
            <header className="flex flex-wrap items-start justify-between gap-3">
              <div className="flex flex-col gap-1">
                <h2 id="generation-job-title" className="text-title-3 font-semibold">
                  {t('admin.generation.jobTitle', { type: humanize(data.taskType) })}
                </h2>
                <p className="text-caption text-ink-muted">
                  {humanize(data.origin)} · {data.requestedBy} · {data.promptVersion ?? '—'} · {data.modelId ?? '—'}
                </p>
              </div>
              <JobStatusBadge status={data.status} />
            </header>
            <ol className="flex flex-col gap-3">
              {data.slots.map((slot) => (
                <SlotItem
                  key={slot.slot}
                  slot={slot}
                  onReport={() => slot.reportId && setReport(slot.reportId)}
                  onItemSet={() => slot.itemSetId && setItemSet(slot.itemSetId)}
                />
              ))}
            </ol>
            <div className="flex justify-end">
              <Button variant="secondary" onClick={onClose}>
                {t('admin.detail.close')}
              </Button>
            </div>
          </>
        )}
      </Modal>
      <ReportDialog reportId={report} onClose={() => setReport(null)} />
      <ItemSetDialog itemSetId={itemSet} onClose={() => setItemSet(null)} />
    </>
  );
}

function SlotItem({
  slot,
  onReport,
  onItemSet,
}: {
  slot: GenerationSlot;
  onReport: () => void;
  onItemSet: () => void;
}) {
  const { t } = useTranslation();
  return (
    <li className="flex flex-col gap-2 rounded-lg border border-border p-3">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <span className="font-semibold">
          {t('admin.generation.slot', { slot: slot.slot })} · {humanize(slot.status)} ·{' '}
          {t('admin.generation.attempts', { count: slot.attempts })}
        </span>
        <div className="flex gap-2">
          {slot.reportId && (
            <Button variant="ghost" className="h-8 px-3 text-caption" onClick={onReport}>
              {t('admin.generation.report')}
            </Button>
          )}
          {slot.itemSetId && (
            <Button variant="secondary" className="h-8 px-3 text-caption" onClick={onItemSet}>
              {t('admin.generation.openSet')}
            </Button>
          )}
        </div>
      </div>
      {slot.topic && <p className="text-caption text-ink">{slot.topic}</p>}
      {slot.feedback && (
        <p className="whitespace-pre-wrap text-caption text-ink-muted">
          {t('admin.generation.feedback')}: {slot.feedback}
        </p>
      )}
    </li>
  );
}

function ReportDialog({ reportId, onClose }: { reportId: string | null; onClose: () => void }) {
  const { t } = useTranslation();
  const { data } = useQuery({ ...validationReportQuery(reportId ?? ''), enabled: reportId !== null });
  const lines = data ? violations(data) : [];
  const solver = data ? solverLines(data) : [];
  const reasons = data ? reviewReasons(data) : [];
  return (
    <Modal open={reportId !== null} onClose={onClose} labelledBy="validation-report-title">
      {data && (
        <>
          <header className="flex flex-col gap-1">
            <h2 id="validation-report-title" className="text-title-3 font-semibold">
              {t('admin.generation.reportTitle', { slot: data.slot, attempt: data.attempt })}
            </h2>
            <p className="text-caption text-ink-muted">
              {t(`admin.generation.verdict.${data.verdict}`)}
              {data.recommendedStatus ? ` · ${t(`admin.status.${data.recommendedStatus}`)}` : ''} · {data.model ?? '—'}
            </p>
          </header>
          <dl className="grid grid-cols-[auto_1fr] gap-x-4 gap-y-1 text-caption">
            <dt className="text-ink-muted">{t('admin.generation.agreement')}</dt>
            <dd>{percent(data.solverAgreement)}</dd>
            <dt className="text-ink-muted">{t('admin.generation.difficulty')}</dt>
            <dd>{data.difficultyB ?? '—'}</dd>
          </dl>
          <section aria-labelledby="report-stages">
            <h3 id="report-stages" className="mb-2 text-body font-semibold">
              {t('admin.generation.stages')}
            </h3>
            <ul className="flex flex-wrap gap-2">
              {data.stages.map((stage, index) => (
                <li
                  key={`${stage.stage}-${index}`}
                  className={cn(
                    'rounded-full border px-2 py-0.5 text-micro font-semibold',
                    stage.passed
                      ? 'border-transparent bg-accent-soft text-accent-on-soft'
                      : 'border-danger text-danger',
                  )}
                >
                  {humanize(stage.stage)}: {stage.passed ? t('admin.generation.passed') : t('admin.generation.failed')}
                </li>
              ))}
            </ul>
          </section>
          {reasons.length > 0 && (
            <section aria-labelledby="report-reasons">
              <h3 id="report-reasons" className="mb-2 text-body font-semibold">
                {t('admin.generation.reasons')}
              </h3>
              <ul className="list-disc pl-5 text-caption">
                {reasons.map((reason) => (
                  <li key={reason}>{reason}</li>
                ))}
              </ul>
            </section>
          )}
          {lines.length > 0 && (
            <section aria-labelledby="report-rules">
              <h3 id="report-rules" className="mb-2 text-body font-semibold">
                {t('admin.generation.rules')}
              </h3>
              <ul className="flex flex-col gap-1 text-caption">
                {lines.map((line, index) => (
                  <li key={`${line.code}-${index}`}>
                    <span className={cn('font-semibold', line.severity === 'FAIL' ? 'text-danger' : 'text-ink')}>
                      {line.severity}
                    </span>{' '}
                    {line.detail}
                  </li>
                ))}
              </ul>
            </section>
          )}
          {solver.length > 0 && (
            <section aria-labelledby="report-solver">
              <h3 id="report-solver" className="mb-2 text-body font-semibold">
                {t('admin.generation.solver')}
              </h3>
              <table className="w-full border-collapse text-left text-caption">
                <thead className="text-ink-muted">
                  <tr>
                    <th scope="col" className="py-1 pr-3">
                      #
                    </th>
                    <th scope="col" className="py-1 pr-3">
                      {t('admin.generation.answer')}
                    </th>
                    <th scope="col" className="py-1 pr-3">
                      {t('admin.generation.confidence')}
                    </th>
                    <th scope="col" className="py-1">
                      {t('admin.generation.verdictColumn')}
                    </th>
                  </tr>
                </thead>
                <tbody>
                  {solver.map((line) => (
                    <tr key={line.itemOrdinal} className="border-t border-border">
                      <td className="py-1 pr-3">{line.itemOrdinal}</td>
                      <td className="py-1 pr-3">{line.answer}</td>
                      <td className="py-1 pr-3">{percent(line.confidence)}</td>
                      <td className="py-1">{humanize(line.verdict)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </section>
          )}
          <section aria-label={t('admin.generation.payload')}>
            <h3 className="mb-2 text-body font-semibold">{t('admin.generation.payload')}</h3>
            <pre
              tabIndex={0}
              aria-label={t('admin.generation.payload')}
              className="max-h-[36vh] overflow-auto whitespace-pre-wrap rounded-lg bg-surface-sunken p-3 text-micro focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-focus-ring"
            >
              {JSON.stringify(Object.keys(data.payload).length > 0 ? data.payload : data.draft, null, 2)}
            </pre>
          </section>
          <div className="flex justify-end">
            <Button variant="secondary" onClick={onClose}>
              {t('admin.detail.close')}
            </Button>
          </div>
        </>
      )}
    </Modal>
  );
}
