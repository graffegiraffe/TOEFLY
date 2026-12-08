import { useCallback, useEffect, useMemo, useState } from 'react';
import type { Attempt } from '@/api/generated/practice';
import { examAnswerTransport } from '@/api/mockexam';
import type { PlayerSession } from '@/components/practice/task-player';
import type { SaveState } from '@/components/practice/use-attempt-session';
import { AnswerSync } from '@/lib/practice/answer-sync';
import { fromApi, type Answer } from '@/lib/practice/answers';

const noop = () => undefined;

/**
 * Answers of the closed tasks of one exam module (US-06.03 in Exam): saved within 2 s through mockexam-service, kept
 * in local storage while offline and sent in order once the network is back. Audio replays do not exist in Exam, so
 * the player callbacks for them do nothing.
 */
export function useExamAnswers(
  sessionId: string,
  moduleId: string,
  attempts: readonly Attempt[],
  onModuleGone: (code: string) => void,
) {
  const [gone, setGone] = useState<string | null>(null);
  const initial = useMemo(() => {
    const answers: Record<string, Answer | null> = {};
    attempts.forEach((attempt) =>
      attempt.items.forEach((item) => {
        answers[item.itemId] = fromApi(item.answer);
      }),
    );
    return answers;
  }, [attempts]);
  const sync = useMemo(() => {
    const types: Record<string, Answer['type']> = {};
    Object.entries(initial).forEach(([itemId, answer]) => {
      if (answer) types[itemId] = answer.type;
    });
    return new AnswerSync(
      `exam.${moduleId}`,
      0,
      examAnswerTransport(sessionId, moduleId, types, (code) => setGone(code)),
    );
    // one sync per module; the initial answers only seed the types
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [sessionId, moduleId]);
  const [answers, setAnswers] = useState<Record<string, Answer | null>>(() => ({ ...initial, ...sync.unsynced }));
  const [saveState, setSaveState] = useState<SaveState>('idle');

  useEffect(() => {
    if (gone) onModuleGone(gone);
  }, [gone, onModuleGone]);

  useEffect(() => sync.onChange(() => setSaveState(sync.hasPending ? 'saving' : 'saved')), [sync]);
  useEffect(() => () => sync.dispose(), [sync]);

  useEffect(() => {
    const retry = () => {
      if (!sync.hasPending) return;
      sync.flush().then(
        () => setSaveState('saved'),
        () => setSaveState('offline'),
      );
    };
    window.addEventListener('online', retry);
    const unsubscribe = sync.onChange(() => {
      if (sync.hasPending && !navigator.onLine) setSaveState('offline');
    });
    // answers left on this device by an earlier visit go out right away
    retry();
    return () => {
      window.removeEventListener('online', retry);
      unsubscribe();
    };
  }, [sync]);

  const setAnswer = useCallback(
    (itemId: string, answer: Answer | null) => {
      setAnswers((current) => ({ ...current, [itemId]: answer }));
      sync.change(itemId, answer);
    },
    [sync],
  );

  const session: PlayerSession = useMemo(
    () => ({ answers, setAnswer, countReplay: noop, setMediaActive: noop }),
    [answers, setAnswer],
  );

  /** Sends what is waiting; throws while offline. */
  const flush = useCallback(async () => {
    sync.dispose();
    await sync.flush();
  }, [sync]);

  /** The module is handed in: nothing is left to send. */
  const forget = useCallback(() => sync.forget(), [sync]);

  return { session, answers, saveState, flush, forget };
}
