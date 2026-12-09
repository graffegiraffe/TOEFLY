import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useNavigate } from '@tanstack/react-router';
import { useCallback, useEffect, useState } from 'react';
import { createPortal } from 'react-dom';
import { useTranslation } from 'react-i18next';
import type { ExamModule, ExamModuleTransition } from '@/api/generated/mockexam';
import { currentModuleQuery, examKeys, ExamProblemError, examSessionQuery, useAbandonExam } from '@/api/mockexam';
import { useHideTutor } from '@/components/tutor/use-tutor';
import { Button } from '@/components/ui/button';
import { EmptyState } from '@/components/ui/empty-state';
import { ConfirmDialog } from '@/components/writing/confirm-dialog';
import { clockOffset, nextOffset, RunnerMemory, secondsLeft, sessionTarget, SYNC_MS } from '@/lib/exam';
import { ExamModuleRunner } from './exam-module';
import { SectionTransition } from './section-transition';

/** The runner covers the app frame: no sidebar, no Toefly Tutor (docs/07-ux-ui.md §4.2, AC-17.05.1). */
/**
 * The exam covers the whole window. A portal to <body>, since <main> of the app shell is its own stacking context and
 * would keep the layer under the sidebar and the tutor button.
 */
function FullScreen({ children }: { children: React.ReactNode }) {
  return createPortal(<div className="fixed inset-0 z-50 overflow-auto bg-canvas">{children}</div>, document.body);
}

/**
 * Exam runner (docs/07-ux-ui.md §5.4, §5.12): reads the current module of the session, keeps the server clock
 * (re-read every 15 s and on return to the tab, AC-06.02.1/4), moves between modules without a screen inside a section
 * and with SectionTransition between sections, resumes after a reload and ends on the result.
 */
export function ExamRunner({ sessionId }: { sessionId: string }) {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const client = useQueryClient();
  useHideTutor(true);
  const [memory] = useState(() => new RunnerMemory(sessionId));
  const session = useQuery(examSessionQuery(sessionId));
  const current = useQuery({
    ...currentModuleQuery(sessionId),
    refetchInterval: SYNC_MS,
    refetchOnWindowFocus: 'always',
  });
  const kind = session.data?.kind ?? 'MOCK_EXAM';
  const goResult = useCallback(
    (of: string) =>
      void navigate({
        to: of === 'DIAGNOSTIC' ? '/diagnostic/$sessionId/result' : '/exams/$sessionId/result',
        params: { sessionId },
        replace: true,
      }),
    [navigate, sessionId],
  );

  // ── server clock ──
  const [offset, setOffset] = useState<number | null>(null);
  const [readAt, setReadAt] = useState(0);
  if (current.data && current.data.receivedAt !== readAt) {
    setReadAt(current.data.receivedAt);
    setOffset(nextOffset(offset, clockOffset(current.data.module.serverTime, current.data.receivedAt)));
  }

  // ── section transitions ──
  const [shown, setShown] = useState<{ moduleId: string; section: string } | null>(null);
  const [transition, setTransition] = useState<{ from: string; module: ExamModule } | null>(null);
  const module = current.data?.module;
  if (module && shown?.moduleId !== module.moduleId) {
    if (shown && shown.section !== module.section) setTransition({ from: shown.section, module });
    setShown({ moduleId: module.moduleId, section: module.section });
  }

  // ── away from the tab (AC-06.02.4) ──
  const [away, setAway] = useState(false);
  useEffect(() => {
    let hiddenAt = 0;
    const onVisibility = () => {
      if (document.visibilityState === 'hidden') {
        hiddenAt = Date.now();
      } else if (hiddenAt && Date.now() - hiddenAt > 2000) {
        setAway(true);
        void client.invalidateQueries({ queryKey: examKeys.module(sessionId) });
      }
    };
    document.addEventListener('visibilitychange', onVisibility);
    return () => document.removeEventListener('visibilitychange', onVisibility);
  }, [client, sessionId]);
  useEffect(() => {
    if (!away) return;
    const timer = setTimeout(() => setAway(false), 6000);
    return () => clearTimeout(timer);
  }, [away]);

  // ── the session is over: the result, or the intro after an abandonment ──
  const closed =
    current.error instanceof ExamProblemError && (current.error.status === 409 || current.error.status === 404);
  useEffect(() => {
    if (!closed) return;
    void session.refetch().then(({ data }) => {
      if (!data) return;
      const target = sessionTarget(data.status);
      if (target === 'result') {
        memory.clear();
        goResult(data.kind);
      } else if (target === 'intro') {
        memory.clear();
        void navigate({ to: data.kind === 'DIAGNOSTIC' ? '/diagnostic' : '/exams/start', replace: true });
      }
    });
    // runs once per closing
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [closed]);

  const onGone = useCallback(() => {
    void client.invalidateQueries({ queryKey: examKeys.module(sessionId) });
    void client.invalidateQueries({ queryKey: examKeys.session(sessionId) });
  }, [client, sessionId]);

  const onTransition = useCallback(
    (next: ExamModuleTransition, questions: number) => {
      client.setQueryData(examKeys.session(sessionId), next.session);
      if (!next.nextModule) {
        memory.clear();
        void client.invalidateQueries({ queryKey: ['mockexam'] });
        void client.invalidateQueries({ queryKey: ['planning'] });
        goResult(kind);
        return;
      }
      if (module && next.nextModule.section === module.section) {
        // numbering runs on from the router module into the second one (docs/07 §5.12)
        memory.setOffset(next.nextModule.moduleId, memory.offset(module.moduleId) + questions);
      }
      client.setQueryData(examKeys.module(sessionId), { module: next.nextModule, receivedAt: Date.now() });
    },
    [client, goResult, kind, memory, module, sessionId],
  );

  // ── exit (AC-12.02.5) ──
  const [exiting, setExiting] = useState(false);
  const abandon = useAbandonExam(sessionId);
  const exit = async () => {
    try {
      await abandon.mutateAsync();
    } catch {
      // the 24-hour rule abandons it on the server anyway
    }
    memory.clear();
    void navigate({ to: kind === 'DIAGNOSTIC' ? '/' : '/progress', replace: true });
  };

  if (current.isPending || (current.data && offset === null)) {
    return (
      <FullScreen>
        <div className="m-6 h-96 animate-pulse rounded-xl bg-surface-sunken" aria-busy="true" />
      </FullScreen>
    );
  }
  if (closed) {
    return (
      <FullScreen>
        <div className="m-6 h-96 animate-pulse rounded-xl bg-surface-sunken" aria-busy="true" />
      </FullScreen>
    );
  }
  if (current.isError || !module) {
    return (
      <FullScreen>
        <EmptyState
          title={t('exam.runner.loadError')}
          action={
            <Button variant="secondary" onClick={() => void current.refetch()}>
              {t('exam.runner.retry')}
            </Button>
          }
        />
      </FullScreen>
    );
  }

  return (
    <FullScreen>
      {transition ? (
        <SectionTransition
          from={transition.from}
          to={transition.module.section}
          minutes={Math.round(transition.module.timeLimitSeconds / 60)}
          left={secondsLeft(transition.module.deadlineAt, offset ?? 0, readAt)}
          onContinue={() => setTransition(null)}
        />
      ) : (
        <ExamModuleRunner
          key={module.moduleId}
          sessionId={sessionId}
          kind={kind}
          module={module}
          offsetMs={offset ?? 0}
          memory={memory}
          onTransition={onTransition}
          onGone={onGone}
          onExit={() => setExiting(true)}
        />
      )}
      {away && (
        <p
          role="status"
          className="fixed bottom-4 left-1/2 z-50 -translate-x-1/2 rounded-lg bg-surface px-4 py-2 text-caption font-semibold text-ink shadow-modal"
        >
          {t('exam.runner.away')}
        </p>
      )}
      <ConfirmDialog
        open={exiting}
        title={kind === 'DIAGNOSTIC' ? t('exam.runner.exitTitleDiagnostic') : t('exam.runner.exitTitle')}
        text={t('exam.runner.exitText')}
        confirm={t('exam.runner.exitConfirm')}
        cancel={t('exam.runner.exitCancel')}
        onConfirm={() => void exit()}
        onCancel={() => setExiting(false)}
      />
    </FullScreen>
  );
}
