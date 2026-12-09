import { ArrowRight, LogOut, Timer } from 'lucide-react';
import { useCallback, useEffect, useEffectEvent, useMemo, useRef, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { submitExamDraft } from '@/api/assessment';
import type { ExamModule, ExamModuleTransition } from '@/api/generated/mockexam';
import { attemptOf, ExamProblemError, submitExamModule } from '@/api/mockexam';
import { newKey } from '@/api/practice';
import { AttemptBody } from '@/components/practice/task-player';
import { PrepGate } from '@/components/speaking/prep-gate';
import { Button } from '@/components/ui/button';
import { ConfirmDialog } from '@/components/writing/confirm-dialog';
import { cn } from '@/lib/cn';
import {
  dueWarning,
  firstOpenStep,
  isModuleGone,
  PRODUCTION_LEAD_SECONDS,
  questionCount,
  questionLabel,
  secondsLeft,
  silentWarnings,
  stepsOf,
  WARNING_SECONDS,
  type RunnerMemory,
} from '@/lib/exam';
import { OfflineError } from '@/lib/practice/answer-sync';
import { isAnswered } from '@/lib/practice/answers';
import { formatClock } from '@/lib/timer';
import { ExamProduction } from './exam-production';
import { useExamAnswers } from './use-exam-answers';

interface ExamModuleRunnerProps {
  sessionId: string;
  kind: string;
  /** The module as the server last gave it; the runner keeps its first copy and reads only the deadline later. */
  module: ExamModule;
  /** Server clock minus device clock, ms. */
  offsetMs: number;
  memory: RunnerMemory;
  onTransition: (transition: ExamModuleTransition, questions: number) => void;
  /** The module is no longer current on the server (time ran out, already handed in): read the session again. */
  onGone: () => void;
  onExit: () => void;
}

type Phase = 'idle' | 'finishing' | 'offline' | 'error';

/**
 * One module of the diagnostic or mock exam (docs/07-ux-ui.md §5.12, US-06.02): a strict server timer, Next only,
 * answers saved through mockexam-service, Writing and Speaking in their own players, and the hand-in when the
 * learner finishes or the time runs out.
 */
export function ExamModuleRunner({
  sessionId,
  kind,
  module,
  offsetMs,
  memory,
  onTransition,
  onGone,
  onExit,
}: ExamModuleRunnerProps) {
  const { t } = useTranslation();
  const [initial] = useState(module);
  const moduleId = initial.moduleId;
  const attempts = useMemo(() => initial.attempts.map((entry) => attemptOf(entry.attempt)), [initial]);
  const steps = useMemo(
    () =>
      stepsOf({
        attempts: attempts.map((attempt) => ({
          attemptId: attempt.attemptId,
          taskType: attempt.taskType,
          items: attempt.items,
        })),
        productions: initial.productions,
      }),
    [attempts, initial],
  );
  const answers = useExamAnswers(sessionId, moduleId, attempts, onGone);
  const [index, setIndex] = useState(
    () => memory.step(moduleId) ?? firstOpenStep(steps, (itemId) => isAnswered(answers.answers[itemId])),
  );
  const [offset] = useState(() => memory.offset(moduleId));
  const [knownIds] = useState<string[]>(() =>
    initial.productions
      .map((production) => production.submissionId ?? memory.submission(moduleId, production.itemSetId))
      .filter((id): id is string => Boolean(id)),
  );
  // Writing and Speaking submissions of the module, handed in with it (read only by the hand-in, never rendered)
  const submissionIds = useRef(knownIds);
  const remember = useCallback((id: string) => {
    if (!submissionIds.current.includes(id)) submissionIds.current = [...submissionIds.current, id];
  }, []);
  const [gate, setGate] = useState(initial.section === 'SPEAKING' && initial.productions.length > 0);
  const [phase, setPhase] = useState<Phase>('idle');
  const [confirming, setConfirming] = useState(false);
  const [submitKey] = useState(() => newKey());
  const finishing = useRef(false);

  // ── clock ──
  const [now, setNow] = useState(() => Date.now());
  const left = secondsLeft(module.deadlineAt, offsetMs, now);
  const [shown, setShown] = useState(() => silentWarnings(initial.timeLimitSeconds));
  const [warning, setWarning] = useState<number | null>(null);
  const due = dueWarning(left, shown);
  if (due !== null) {
    setShown(new Set([...shown, ...WARNING_SECONDS.filter((threshold) => threshold >= due)]));
    setWarning(due);
  }
  useEffect(() => {
    if (warning === null) return;
    const timer = setTimeout(() => setWarning(null), 8000);
    return () => clearTimeout(timer);
  }, [warning]);

  const go = (next: number) => {
    setIndex(next);
    memory.setStep(moduleId, next);
  };

  const finish = useCallback(
    async (options: { speakingSkipped?: boolean } = {}) => {
      if (finishing.current) return;
      finishing.current = true;
      setConfirming(false);
      setPhase('finishing');
      try {
        await answers.flush();
      } catch {
        // what is left stays on this device; the server hands in what it accepted
      }
      const ids = submissionIds.current;
      for (const id of ids) {
        if (!memory.isSubmitted(id) && (await submitExamDraft(id))) memory.markSubmitted(id);
      }
      try {
        const transition = await submitExamModule(sessionId, moduleId, submitKey, {
          submissionIds: ids,
          speakingSkipped: options.speakingSkipped,
        });
        answers.forget();
        onTransition(transition, questionCount(steps));
      } catch (error) {
        finishing.current = false;
        if (error instanceof ExamProblemError && (isModuleGone(error.code) || error.code === 'exam-session-closed')) {
          setPhase('idle');
          onGone();
          return;
        }
        setPhase(error instanceof OfflineError ? 'offline' : 'error');
      }
    },
    [answers, memory, moduleId, onGone, onTransition, sessionId, steps, submitKey],
  );

  // AC-06.02.2: the module goes in by itself at 0:00; Writing and Speaking a few seconds earlier, so they still count.
  // The clock tick checks the deadline, so no render effect sets state.
  const lead = initial.productions.length ? PRODUCTION_LEAD_SECONDS : 0;
  const tick = useEffectEvent(() => {
    const at = Date.now();
    setNow(at);
    if (secondsLeft(module.deadlineAt, offsetMs, at) <= lead) void finish();
  });
  useEffect(() => {
    const timer = setInterval(() => tick(), 250);
    return () => clearInterval(timer);
  }, []);

  // AC-06.03.2: the hand-in goes out by itself once the network is back
  const retry = useEffectEvent(() => void finish());
  useEffect(() => {
    if (phase !== 'offline') return;
    const online = () => retry();
    window.addEventListener('online', online);
    return () => window.removeEventListener('online', online);
  }, [phase]);

  const step = steps[Math.min(index, steps.length - 1)];
  const isLast = index >= steps.length - 1;
  const total = questionCount(steps);
  const label = questionLabel(steps, Math.min(index, steps.length - 1), offset);
  const linear = initial.stage === 'LINEAR';
  const sectionName = t(`exam.section.${initial.section}`);
  const questionText = linear
    ? label.from === label.to
      ? t('exam.runner.questionOf', { n: label.from, total: offset + total })
      : t('exam.runner.questionsOf', { from: label.from, to: label.to, total: offset + total })
    : label.from === label.to
      ? t('exam.runner.question', { n: label.from })
      : t('exam.runner.questions', { from: label.from, to: label.to });

  const productionDone = (submissionId: string) => {
    remember(submissionId);
    if (isLast) {
      void finish();
    } else {
      go(index + 1);
    }
  };

  const busy = phase === 'finishing';

  return (
    <div className="flex min-h-dvh flex-col" data-testid="exam-runner">
      <header className="sticky top-0 z-10 flex h-14 flex-none items-center gap-3 border-b border-border bg-surface px-4">
        <p className="min-w-0 flex-1 truncate text-body font-semibold text-ink" data-testid="exam-title">
          {t('exam.runner.title', { kind: t(`exam.kind.${kind}`), section: sectionName })}
        </p>
        {!gate && step && (
          <p className="hidden text-caption text-ink-muted sm:block" data-testid="exam-question">
            {questionText}
          </p>
        )}
        <span
          role="timer"
          aria-live="off"
          aria-label={t('exam.runner.timer')}
          data-testid="exam-timer"
          className={cn(
            'inline-flex items-center gap-1 rounded-lg bg-surface-sunken px-2 py-1 font-mono text-body tabular-nums',
            left <= 60 ? 'text-danger' : 'text-ink',
          )}
        >
          <Timer className="size-4" aria-hidden="true" />
          {formatClock(left)}
        </span>
        <button
          type="button"
          onClick={onExit}
          aria-label={kind === 'DIAGNOSTIC' ? t('exam.runner.exitDiagnostic') : t('exam.runner.exit')}
          className="inline-flex items-center gap-1 rounded-lg px-2 py-1 text-caption font-semibold text-ink-muted hover:bg-surface-sunken hover:text-ink focus-visible:outline-2 focus-visible:outline-focus-ring"
        >
          <LogOut className="size-4" aria-hidden="true" />
          <span className="hidden sm:inline">
            {kind === 'DIAGNOSTIC' ? t('exam.runner.exitDiagnostic') : t('exam.runner.exit')}
          </span>
        </button>
      </header>
      {!gate && step && (
        <p className="border-b border-border bg-surface px-4 py-1.5 text-caption text-ink-muted sm:hidden">
          {questionText}
        </p>
      )}
      {warning !== null && (
        <p
          role="status"
          className="border-b border-border bg-warning-soft px-4 py-2 text-center text-caption font-semibold text-ink"
        >
          {t('exam.runner.warning', { count: warning / 60 })}
        </p>
      )}

      <main className="flex-1 bg-surface-task">
        <div className="mx-auto w-full max-w-[1120px] p-4 md:p-6">
          {gate ? (
            <div className="mx-auto flex max-w-xl flex-col gap-4 py-6">
              <PrepGate
                onReady={() => setGate(false)}
                skip={
                  kind === 'DIAGNOSTIC'
                    ? { label: t('exam.speaking.skip'), onSkip: () => void finish({ speakingSkipped: true }) }
                    : undefined
                }
              />
            </div>
          ) : step?.kind === 'items' ? (
            <div key={step.attemptIndex}>
              <AttemptBody
                attempt={attempts[step.attemptIndex]!}
                itemIndex={step.itemIndex ?? 0}
                session={answers.session}
                exam
              />
            </div>
          ) : step?.kind === 'production' ? (
            <ExamProduction
              key={step.productionIndex}
              sessionId={sessionId}
              moduleId={moduleId}
              production={initial.productions[step.productionIndex]!}
              memory={memory}
              onCreated={remember}
              onDone={productionDone}
            />
          ) : null}
        </div>
      </main>

      {!gate && step?.kind === 'items' && (
        <footer className="sticky bottom-0 flex flex-wrap items-center gap-3 border-t border-border bg-surface px-4 py-3">
          <span className="text-caption text-ink-muted">{t('exam.runner.noBack')}</span>
          <span aria-live="polite" className="ml-auto text-caption text-ink-muted">
            {answers.saveState === 'saving' && t('practice.player.saving')}
            {answers.saveState === 'saved' && t('practice.player.saved')}
            {answers.saveState === 'offline' && t('practice.player.savedOffline')}
          </span>
          {isLast ? (
            <Button onClick={() => setConfirming(true)} disabled={busy}>
              {busy ? t('exam.runner.finishing') : t('exam.runner.finish')}
            </Button>
          ) : (
            <Button onClick={() => go(index + 1)} disabled={busy}>
              {t('exam.runner.next')}
              <ArrowRight className="size-4" aria-hidden="true" />
            </Button>
          )}
        </footer>
      )}
      {(phase === 'offline' || phase === 'error') && (
        <div role="alert" className="flex items-center justify-end gap-3 bg-surface px-4 py-2 text-caption text-danger">
          {phase === 'offline' ? t('exam.runner.offline') : t('exam.runner.error')}
          {phase === 'error' && (
            <Button variant="secondary" onClick={() => void finish()}>
              {t('exam.runner.retry')}
            </Button>
          )}
        </div>
      )}

      <ConfirmDialog
        open={confirming}
        title={t('exam.runner.finishTitle')}
        text={t('exam.runner.finishText')}
        confirm={t('exam.runner.finishConfirm')}
        cancel={t('exam.runner.finishCancel')}
        onConfirm={() => void finish()}
        onCancel={() => setConfirming(false)}
      />
    </div>
  );
}
