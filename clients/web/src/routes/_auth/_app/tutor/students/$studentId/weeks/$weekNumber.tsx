import { useQuery } from '@tanstack/react-query';
import { createFileRoute, Link, notFound } from '@tanstack/react-router';
import { ArrowLeft } from 'lucide-react';
import { useState, type FormEvent } from 'react';
import { useTranslation } from 'react-i18next';
import { studentWeeksQuery, tutorWeekQuery, useWeekEditor, type NewWeekTask } from '@/api/classroom';
import { Section } from '@/api/generated/content';
import { WeekSection, WeekStatus, type Week, type WeekTask } from '@/api/generated/planning';
import { api } from '@/api/client';
import { AutoPublishCountdown } from '@/components/classroom/countdown';
import { WorkspaceGate } from '@/components/classroom/workspace-gate';
import { inputClass, labelClass } from '@/components/settings/settings-ui';
import { Button } from '@/components/ui/button';
import { Card } from '@/components/ui/card';
import { EmptyState } from '@/components/ui/empty-state';
import { editable, isTutor, problemFrom, removable, tasksByDay } from '@/lib/classroom';

export const Route = createFileRoute('/_auth/_app/tutor/students/$studentId/weeks/$weekNumber')({
  beforeLoad: ({ context }) => {
    if (!isTutor(context.session.user.roles)) {
      throw notFound();
    }
  },
  component: () => <WorkspaceGate>{() => <WeekEditorPage />}</WorkspaceGate>,
});

/** 409 and 412 answers of the week editor: the week moved on, or someone else saved first (docs/07 §5.23). */
export function editorErrorKey(error: unknown): string {
  const problem = problemFrom(error);
  if (problem?.status === 412) return 'classroom.editor.stale';
  if (problem?.status === 409) return 'classroom.editor.conflict';
  if (problem?.status === 403) return 'classroom.student.notYours';
  if (problem?.status === 422 || problem?.status === 400) return 'classroom.editor.invalid';
  return 'errors.generic';
}

function WeekEditorPage() {
  const { t } = useTranslation();
  const { studentId, weekNumber } = Route.useParams();
  const weeks = useQuery(studentWeeksQuery(studentId));
  const summary = weeks.data?.find((week) => String(week.weekNo) === weekNumber);
  const week = useQuery({ ...tutorWeekQuery(summary?.weekId ?? 'none'), enabled: Boolean(summary) });

  const back = (
    <Link
      to="/tutor/students/$studentId"
      params={{ studentId }}
      className="inline-flex items-center gap-1 self-start text-caption font-semibold text-link hover:text-link-hover"
    >
      <ArrowLeft className="size-4" aria-hidden="true" />
      {t('classroom.student.back')}
    </Link>
  );
  if (weeks.isPending || (summary && week.isPending)) {
    return <div className="h-96 animate-pulse rounded-xl bg-surface-sunken" aria-busy="true" />;
  }
  if (weeks.isError || week.isError || !summary || !week.data) {
    const forbidden = problemFrom(weeks.error ?? week.error)?.status === 403;
    return (
      <div className="flex flex-col gap-6">
        {back}
        <EmptyState title={t(forbidden ? 'classroom.student.notYours' : 'classroom.editor.notFound')} />
      </div>
    );
  }
  return (
    <div className="flex flex-col gap-6">
      {back}
      <Editor week={week.data} />
    </div>
  );
}

function Editor({ week }: { week: Week & { version: number } }) {
  const { t, i18n } = useTranslation();
  const editor = useWeekEditor(week.weekId, week.version);
  const canEdit = editable(week);
  const awaiting = week.status === WeekStatus.AwaitingTutorApproval;
  const byDay = tasksByDay(week);
  // The client parses plan dates as local midnight (runtime parseDate), so days are counted and shown locally.
  const dayFormat = new Intl.DateTimeFormat(i18n.language, { weekday: 'short', month: 'short', day: 'numeric' });
  const days = Array.from({ length: week.dayCount }, (_, offset) => {
    const date = new Date(week.startDate);
    date.setDate(date.getDate() + offset);
    return { index: offset + 1, label: dayFormat.format(date) };
  });
  const failed = [editor.add, editor.remove, editor.patch, editor.approve].find((mutation) => mutation.isError);
  const busy = [editor.add, editor.remove, editor.patch, editor.approve].some((mutation) => mutation.isPending);

  return (
    <>
      <header className="flex flex-wrap items-start justify-between gap-3">
        <div className="flex flex-col gap-1">
          <h1 className="text-title-1 font-semibold tracking-tight text-ink">
            {t('weeks.weekTitle', { number: week.weekNo })}
          </h1>
          <p className="text-body text-ink-muted">{t(`classroom.weekStatus.${week.status}`)}</p>
          {awaiting && week.approvalDeadline && <AutoPublishCountdown deadline={week.approvalDeadline} />}
        </div>
        {awaiting && (
          <Button onClick={() => editor.approve.mutate(undefined)} disabled={busy}>
            {t('classroom.editor.approve')}
          </Button>
        )}
      </header>
      {editor.approve.isSuccess && <p className="text-body text-success">{t('classroom.editor.approved')}</p>}
      {failed && (
        <p role="alert" className="rounded-[10px] bg-danger-soft px-3 py-2 text-body text-danger">
          {t(editorErrorKey(failed.error))}
        </p>
      )}
      {!canEdit && <p className="text-body text-ink-muted">{t('classroom.editor.readOnly')}</p>}
      {week.rationale && (
        <Card>
          <h2 className="mb-1 font-semibold text-ink">{t('classroom.editor.rationale')}</h2>
          <p className="whitespace-pre-wrap text-body text-ink-muted">{week.rationale}</p>
        </Card>
      )}
      <div className="grid gap-4 md:grid-cols-2 xl:grid-cols-3">
        {days.map((day) => (
          <Card key={day.index} className="flex flex-col gap-2">
            <h2 className="font-semibold text-ink">{day.label}</h2>
            {(byDay.get(day.index) ?? []).length === 0 && (
              <p className="text-caption text-ink-muted">{t('classroom.editor.restDay')}</p>
            )}
            <ul className="flex flex-col gap-2">
              {(byDay.get(day.index) ?? []).map((task) => (
                <TaskItem
                  key={task.taskId}
                  task={task}
                  days={days}
                  canEdit={canEdit && !busy}
                  onRemove={() => editor.remove.mutate(task.taskId)}
                  onMove={(dayIndex) => editor.patch.mutate({ taskId: task.taskId, change: { dayIndex } })}
                />
              ))}
            </ul>
          </Card>
        ))}
      </div>
      {canEdit && (
        <div className="grid gap-4 lg:grid-cols-2">
          <AddFromBank days={days} disabled={busy} onAdd={(request) => editor.add.mutate(request)} />
          <AddLink days={days} disabled={busy} onAdd={(request) => editor.add.mutate(request)} />
        </div>
      )}
    </>
  );
}

type Day = { index: number; label: string };

function TaskItem({
  task,
  days,
  canEdit,
  onRemove,
  onMove,
}: {
  task: WeekTask;
  days: Day[];
  canEdit: boolean;
  onRemove: () => void;
  onMove: (dayIndex: number) => void;
}) {
  const { t } = useTranslation();
  const pending = removable(task);
  return (
    <li className="flex flex-col gap-1 rounded-[10px] bg-surface-sunken px-3 py-2" data-testid="editor-task">
      <span className="font-semibold text-ink">{task.title}</span>
      <span className="text-caption text-ink-muted">
        {[
          t(`classroom.section.${task.section}`),
          t('classroom.editor.minutes', { count: task.estimatedMinutes }),
          task.addedBy ? t('classroom.editor.byTutor') : null,
          pending ? null : t(`classroom.taskStatus.${task.status}`),
        ]
          .filter(Boolean)
          .join(' · ')}
      </span>
      {task.note && <span className="text-caption text-ink">{task.note}</span>}
      {canEdit && pending && (
        <span className="flex flex-wrap items-center gap-2">
          <label className="sr-only" htmlFor={`move-${task.taskId}`}>
            {t('classroom.editor.moveTo')}
          </label>
          <select
            id={`move-${task.taskId}`}
            className="rounded-[8px] border border-border bg-surface px-2 py-1 text-caption text-ink"
            value={task.dayIndex}
            onChange={(event) => onMove(Number(event.target.value))}
          >
            {days.map((day) => (
              <option key={day.index} value={day.index}>
                {t('classroom.editor.moveOption', { day: day.label })}
              </option>
            ))}
          </select>
          <Button variant="ghost" onClick={onRemove}>
            {t('classroom.editor.remove')}
          </Button>
        </span>
      )}
    </li>
  );
}

type AddRequest = NewWeekTask;

function DaySelect({
  id,
  days,
  value,
  onChange,
}: {
  id: string;
  days: Day[];
  value: number;
  onChange: (v: number) => void;
}) {
  const { t } = useTranslation();
  return (
    <div className="flex flex-col gap-1">
      <label className={labelClass} htmlFor={id}>
        {t('classroom.editor.day')}
      </label>
      <select id={id} className={inputClass} value={value} onChange={(event) => onChange(Number(event.target.value))}>
        {days.map((day) => (
          <option key={day.index} value={day.index}>
            {day.label}
          </option>
        ))}
      </select>
    </div>
  );
}

/** Adds an item set from the content bank (AC-23.01.1). */
function AddFromBank({ days, disabled, onAdd }: { days: Day[]; disabled: boolean; onAdd: (r: AddRequest) => void }) {
  const { t } = useTranslation();
  const [section, setSection] = useState<Section>(Section.Reading);
  const [dayIndex, setDayIndex] = useState(days[0]?.index ?? 1);
  const bank = useQuery({
    queryKey: ['content', 'item-sets', 'tutor-bank', section],
    queryFn: () => api.contentItemSets.listItemSets({ section, limit: 20 }),
    staleTime: 5 * 60_000,
  });
  return (
    <Card className="flex flex-col gap-3">
      <h2 className="font-semibold text-ink">{t('classroom.editor.fromBank')}</h2>
      <div className="grid gap-3 sm:grid-cols-2">
        <div className="flex flex-col gap-1">
          <label className={labelClass} htmlFor="bank-section">
            {t('classroom.editor.sectionLabel')}
          </label>
          <select
            id="bank-section"
            className={inputClass}
            value={section}
            onChange={(event) => setSection(event.target.value as Section)}
          >
            {Object.values(Section).map((value) => (
              <option key={value} value={value}>
                {t(`classroom.section.${value}`)}
              </option>
            ))}
          </select>
        </div>
        <DaySelect id="bank-day" days={days} value={dayIndex} onChange={setDayIndex} />
      </div>
      {bank.isPending && <div className="h-20 animate-pulse rounded-[10px] bg-surface-sunken" />}
      {bank.isError && <p className="text-body text-danger">{t('errors.generic')}</p>}
      {bank.data && (
        <ul className="flex max-h-72 flex-col gap-1 overflow-y-auto">
          {bank.data.items.map((item) => (
            <li
              key={item.id}
              className="flex items-center justify-between gap-2 rounded-[10px] px-2 py-1.5 hover:bg-surface-sunken"
            >
              <span className="min-w-0">
                <span className="block truncate text-body text-ink">{item.topic}</span>
                <span className="text-caption text-ink-muted">
                  {t(`practice.taskType.${item.taskType}`)} ·{' '}
                  {t('classroom.editor.minutes', { count: item.estimatedMinutes })}
                </span>
              </span>
              <Button
                variant="secondary"
                disabled={disabled}
                onClick={() =>
                  onAdd({
                    kind: 'ITEM_SET',
                    itemSetId: item.id,
                    dayIndex,
                    weekSection: section as string as WeekSection,
                  })
                }
              >
                {t('classroom.editor.add')}
              </Button>
            </li>
          ))}
        </ul>
      )}
    </Card>
  );
}

/** Adds an external link (AC-23.01.1, `EXTERNAL_RESOURCE`). */
function AddLink({ days, disabled, onAdd }: { days: Day[]; disabled: boolean; onAdd: (r: AddRequest) => void }) {
  const { t } = useTranslation();
  const [url, setUrl] = useState('');
  const [title, setTitle] = useState('');
  const [minutes, setMinutes] = useState(15);
  const [note, setNote] = useState('');
  const [dayIndex, setDayIndex] = useState(days[0]?.index ?? 1);
  const valid = /^https?:\/\/\S+$/i.test(url.trim()) && title.trim().length > 0;
  const submit = (event: FormEvent) => {
    event.preventDefault();
    if (!valid) return;
    onAdd({
      kind: 'EXTERNAL_RESOURCE',
      resourceUrl: url.trim(),
      title: title.trim(),
      estimatedMinutes: minutes,
      dayIndex,
      weekSection: WeekSection.Resources,
      ...(note.trim() ? { note: note.trim() } : {}),
    });
    setUrl('');
    setTitle('');
    setNote('');
  };
  return (
    <Card>
      <form className="flex flex-col gap-3" onSubmit={submit}>
        <h2 className="font-semibold text-ink">{t('classroom.editor.addLink')}</h2>
        <div className="flex flex-col gap-1">
          <label className={labelClass} htmlFor="link-url">
            {t('classroom.editor.url')}
          </label>
          <input id="link-url" type="url" className={inputClass} value={url} onChange={(e) => setUrl(e.target.value)} />
        </div>
        <div className="flex flex-col gap-1">
          <label className={labelClass} htmlFor="link-title">
            {t('classroom.editor.linkTitle')}
          </label>
          <input
            id="link-title"
            className={inputClass}
            maxLength={200}
            value={title}
            onChange={(e) => setTitle(e.target.value)}
          />
        </div>
        <div className="grid gap-3 sm:grid-cols-2">
          <div className="flex flex-col gap-1">
            <label className={labelClass} htmlFor="link-minutes">
              {t('classroom.editor.minutesLabel')}
            </label>
            <input
              id="link-minutes"
              type="number"
              min={1}
              max={180}
              className={inputClass}
              value={minutes}
              onChange={(e) => setMinutes(Math.max(1, Number(e.target.value) || 1))}
            />
          </div>
          <DaySelect id="link-day" days={days} value={dayIndex} onChange={setDayIndex} />
        </div>
        <div className="flex flex-col gap-1">
          <label className={labelClass} htmlFor="link-note">
            {t('classroom.editor.note')}
          </label>
          <input
            id="link-note"
            className={inputClass}
            maxLength={500}
            value={note}
            onChange={(e) => setNote(e.target.value)}
          />
        </div>
        <Button type="submit" variant="secondary" disabled={disabled || !valid} className="self-start">
          {t('classroom.editor.add')}
        </Button>
      </form>
    </Card>
  );
}
