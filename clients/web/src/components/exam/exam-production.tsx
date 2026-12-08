import { useQuery } from '@tanstack/react-query';
import { useEffect, useEffectEvent } from 'react';
import { useTranslation } from 'react-i18next';
import { createExamSubmission, currentVersionOf, submissionQuery, writingItemSetQuery } from '@/api/assessment';
import { SubmissionStatus } from '@/api/generated/assessment';
import type { ExamProductionTask } from '@/api/generated/mockexam';
import { newKey } from '@/api/practice';
import { interviewSessionQuery } from '@/api/tutor';
import { SpeakingPlayer } from '@/components/speaking/speaking-player';
import { Button } from '@/components/ui/button';
import { WritingEditor } from '@/components/writing/writing-editor';
import { withOrdinals, type RunnerMemory } from '@/lib/exam';
import { isInterview, isSpeakingType } from '@/lib/speaking';

interface ExamProductionProps {
  sessionId: string;
  moduleId: string;
  production: ExamProductionTask;
  memory: RunnerMemory;
  /** The submission was handed in (or already was): the runner moves on. */
  onDone: (submissionId: string) => void;
  /** The submission exists: the runner hands it in with the module even if time runs out first. */
  onCreated: (submissionId: string) => void;
}

/**
 * A Writing or Speaking task inside an exam module (docs/05 §6.9): the runner creates an EXAM submission with the
 * session id in assessment-service and shows the same editor or player as in Practice, without a way out.
 */
export function ExamProduction({ sessionId, moduleId, production, memory, onDone, onCreated }: ExamProductionProps) {
  const { t } = useTranslation();
  const { itemSetId } = production;
  const created = useQuery({
    queryKey: ['exam-production', moduleId, itemSetId],
    staleTime: Infinity,
    gcTime: 0,
    retry: 2,
    queryFn: async (): Promise<string> => {
      const known = production.submissionId ?? memory.submission(moduleId, itemSetId);
      if (known) return known;
      const key = memory.creationKey(moduleId, itemSetId, newKey);
      const submission = await createExamSubmission(itemSetId, sessionId, key);
      memory.setSubmission(moduleId, itemSetId, submission.id);
      return submission.id;
    },
  });
  const submissionId = created.data;
  const submission = useQuery({
    ...submissionQuery(submissionId ?? 'none'),
    enabled: Boolean(submissionId),
    staleTime: Infinity,
  });
  const itemSet = useQuery({ ...writingItemSetQuery(itemSetId), enabled: Boolean(submissionId) });
  const speaking = isSpeakingType(production.taskType);
  const interview = useQuery({
    ...interviewSessionQuery(submissionId ?? 'none', itemSetId, null),
    enabled: Boolean(submissionId && isInterview(production.taskType)),
  });

  const created$ = useEffectEvent((id: string) => onCreated(id));
  useEffect(() => {
    if (submissionId) created$(submissionId);
  }, [submissionId]);

  const draft = submission.data ? currentVersionOf(submission.data.submission) : undefined;
  const handedIn = Boolean(submission.data && draft && draft.status !== SubmissionStatus.Draft);
  const done$ = useEffectEvent((id: string) => onDone(id));
  useEffect(() => {
    if (handedIn && submissionId) done$(submissionId);
  }, [handedIn, submissionId]);

  if (created.isError || submission.isError || itemSet.isError) {
    return (
      <div className="flex flex-col items-center gap-3 py-12 text-center">
        <p role="alert" className="text-body text-danger">
          {t('exam.runner.productionError')}
        </p>
        <Button variant="secondary" onClick={() => void created.refetch()}>
          {t('exam.runner.retry')}
        </Button>
      </div>
    );
  }
  const loading =
    !submission.data ||
    !itemSet.data ||
    !draft ||
    handedIn ||
    (isInterview(production.taskType) && interview.isPending);
  if (loading) {
    return (
      <div className="flex h-96 items-center justify-center rounded-xl bg-surface-sunken" aria-busy="true">
        <p className="text-body text-ink-muted">{t('exam.runner.preparing')}</p>
      </div>
    );
  }
  const finish = (next: { id: string }) => {
    memory.markSubmitted(next.id);
    onDone(next.id);
  };
  const set = withOrdinals(itemSet.data, production.itemOrdinals);
  return speaking ? (
    <SpeakingPlayer
      submission={submission.data.submission}
      version={submission.data.version}
      itemSet={set}
      interview={interview.data ?? null}
      gate={false}
      onSubmitted={finish}
    />
  ) : (
    <WritingEditor
      submission={submission.data.submission}
      version={submission.data.version}
      draft={draft}
      itemSet={set}
      onSubmitted={finish}
    />
  );
}
