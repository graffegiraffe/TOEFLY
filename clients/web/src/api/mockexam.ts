import { queryOptions, useMutation, useQueryClient } from '@tanstack/react-query';
import {
  ExamKind,
  ExamSessionStatus,
  type ExamModule,
  type ExamModuleTransition,
  type ExamResult,
  type ExamSession,
} from './generated/mockexam';
import { AnswerValueToJSON, AttemptFromJSON, type Attempt } from './generated/practice';
import { api } from './client';
import { newKey } from './practice';
import { problemCodeOf } from '@/lib/exam';
import { OfflineError, type AnswerTransport } from '@/lib/practice/answer-sync';
import { toApi, type Answer } from '@/lib/practice/answers';

/**
 * mockexam API (docs/05-api-contracts.md §6.9): sessions of the diagnostic and the mock exam, the current module with
 * its server deadline, answers of closed tasks, module hand-in and the result. Every generated client has its own
 * ResponseError class, so problems are read by shape rather than by `instanceof`.
 */

export const RESULT_POLL_MS = 5000;

interface ResponseLike {
  response: Response;
}

export function isResponseError(error: unknown): error is ResponseLike {
  return (
    typeof error === 'object' &&
    error !== null &&
    (error as { name?: unknown }).name === 'ResponseError' &&
    (error as { response?: unknown }).response instanceof Response
  );
}

/** Status and problem code of a failed call; null fields for a network failure. */
export async function problemOf(
  error: unknown,
): Promise<{ status: number | null; code: string | null; body: unknown }> {
  if (!isResponseError(error)) return { status: null, code: null, body: null };
  let body: unknown = null;
  try {
    body = await error.response.clone().json();
  } catch {
    // not a problem document
  }
  return { status: error.response.status, code: problemCodeOf(body), body };
}

export class ExamProblemError extends Error {
  constructor(
    readonly status: number | null,
    readonly code: string | null,
    readonly body: unknown = null,
  ) {
    super(code ?? `exam request failed (${status ?? 'network'})`);
  }
}

async function call<T>(run: () => Promise<T>): Promise<T> {
  try {
    return await run();
  } catch (error) {
    const problem = await problemOf(error);
    if (problem.status === null && (error instanceof TypeError || (error as Error)?.name === 'FetchError')) {
      throw new OfflineError();
    }
    throw new ExamProblemError(problem.status, problem.code, problem.body);
  }
}

export const examKeys = {
  all: ['mockexam'] as const,
  session: (sessionId: string) => ['mockexam', 'session', sessionId] as const,
  module: (sessionId: string) => ['mockexam', 'current-module', sessionId] as const,
  result: (sessionId: string) => ['mockexam', 'result', sessionId] as const,
};

export const examSessionQuery = (sessionId: string) =>
  queryOptions({
    queryKey: examKeys.session(sessionId),
    queryFn: () => call(() => api.examSessions.getExamSession({ sessionId })),
    retry: false,
  });

/** The module in progress; read again every 15 s by the runner for the clock (AC-06.02.1). */
export const currentModuleQuery = (sessionId: string) =>
  queryOptions({
    queryKey: examKeys.module(sessionId),
    queryFn: async (): Promise<{ module: ExamModule; receivedAt: number }> => {
      const module = await call(() => api.examSessions.getCurrentExamModule({ sessionId }));
      return { module, receivedAt: Date.now() };
    },
    retry: false,
    staleTime: 0,
  });

/** The result, polled while Writing or Speaking is still being scored (AC-12.03.3). */
export const examResultQuery = (sessionId: string) =>
  queryOptions({
    queryKey: examKeys.result(sessionId),
    queryFn: () => call(() => api.examResults.getExamResult({ sessionId })),
    retry: false,
    refetchInterval: (query) => (query.state.data?.provisional ? RESULT_POLL_MS : false),
  });

export const examResultsQuery = (kind?: ExamKind) =>
  queryOptions({
    queryKey: ['mockexam', 'results', kind ?? 'all'],
    queryFn: () => call(() => api.examResults.listExamResults({ kind, limit: 20 })),
    retry: false,
  });

/** The session in progress, if any: one at a time per learner (INV-EXM-05). */
export const activeExamQuery = queryOptions({
  queryKey: ['mockexam', 'active'],
  queryFn: async (): Promise<ExamSession | null> => {
    const page = await call(() =>
      api.examSessions.listExamSessions({ status: ExamSessionStatus.InProgress, limit: 1 }),
    );
    return page.items[0] ?? null;
  },
  retry: false,
});

/** The Attempt of a closed task, as the Practice player draws it. */
export function attemptOf(raw: { [key: string]: unknown }): Attempt {
  return AttemptFromJSON(raw);
}

export interface StartedExam {
  sessionId: string;
  /** True when the server answered with the session that was already running (`409 exam-session-active`). */
  resumed: boolean;
}

export function useStartExam() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: async ({ kind, weekTaskId }: { kind: ExamKind; weekTaskId?: string | null }): Promise<StartedExam> => {
      try {
        const session = await call(() =>
          api.examSessions.startExamSession({
            idempotencyKey: newKey(),
            startExamSessionRequest: { kind, weekTaskId: weekTaskId ?? null },
          }),
        );
        client.setQueryData(examKeys.session(session.sessionId), session);
        return { sessionId: session.sessionId, resumed: false };
      } catch (error) {
        if (error instanceof ExamProblemError && error.code === 'exam-session-active') {
          const body = error.body as { sessionId?: unknown } | null;
          if (typeof body?.sessionId === 'string') return { sessionId: body.sessionId, resumed: true };
        }
        throw error;
      }
    },
    onSettled: () => client.invalidateQueries({ queryKey: ['mockexam', 'active'] }),
  });
}

export function useAbandonExam(sessionId: string) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: () => call(() => api.examSessions.abandonExamSession({ sessionId })),
    onSettled: () => client.invalidateQueries({ queryKey: examKeys.all }),
  });
}

export function submitExamModule(
  sessionId: string,
  moduleId: string,
  idempotencyKey: string,
  request: { submissionIds?: string[]; speakingSkipped?: boolean } = {},
): Promise<ExamModuleTransition> {
  return call(() =>
    api.examSessions.submitExamModule({
      sessionId,
      moduleId,
      idempotencyKey,
      submitExamModuleRequest: {
        submissionIds: request.submissionIds?.length ? request.submissionIds : undefined,
        speakingSkipped: request.speakingSkipped || undefined,
      },
    }),
  );
}

/** An empty answer of the same type: the contract has no "clear" for exam answers. */
function emptyOf(type: Answer['type']): Answer {
  switch (type) {
    case 'CHOICE':
      return { type: 'CHOICE', optionIds: [] };
    case 'TEXT':
      return { type: 'TEXT', text: '' };
    case 'SEQUENCE':
      return { type: 'SEQUENCE', fragmentIds: [] };
    case 'MAPPING':
      return { type: 'MAPPING', pairs: [] };
  }
}

/**
 * Answers of an exam module go to mockexam-service, which forwards them to practice-service. There is no version
 * check, so the AnswerSync version is a counter. An answer after the deadline (`409 attempt-time-expired`) or to a
 * module that was handed in (`exam-module-locked`) is dropped and reported to the runner, which moves on.
 */
export function examAnswerTransport(
  sessionId: string,
  moduleId: string,
  initialTypes: Record<string, Answer['type']>,
  onModuleGone: (code: string) => void,
): AnswerTransport {
  const types = new Map(Object.entries(initialTypes));
  const put = async (itemId: string, answer: Answer, version: number) => {
    try {
      await call(() =>
        api.examSessions.recordExamModuleAnswer({
          sessionId,
          moduleId,
          itemId,
          // The practice serializer turns the Set of a choice into an array; the exam API takes the answer as JSON.
          examAnswerRequest: { answer: AnswerValueToJSON(toApi(answer)) as { [key: string]: unknown } },
        }),
      );
    } catch (error) {
      if (
        error instanceof ExamProblemError &&
        (error.code === 'attempt-time-expired' ||
          error.code === 'exam-module-locked' ||
          error.code === 'exam-session-closed')
      ) {
        onModuleGone(error.code);
        return version;
      }
      throw error;
    }
    return version + 1;
  };
  return {
    save: (itemId, answer, version) => {
      types.set(itemId, answer.type);
      return put(itemId, answer, version);
    },
    clear: (itemId, version) => {
      const type = types.get(itemId);
      return type ? put(itemId, emptyOf(type), version) : Promise.resolve(version);
    },
    currentVersion: () => Promise.resolve(0),
  };
}

export function isFinished(result: ExamResult): boolean {
  return !result.provisional && result.overall !== null && result.overall !== undefined;
}
