import { useQuery } from '@tanstack/react-query';
import { createFileRoute, Navigate, notFound, useNavigate } from '@tanstack/react-router';
import { useTranslation } from 'react-i18next';
import { currentVersionOf, submissionQuery, writingItemSetQuery } from '@/api/assessment';
import { api } from '@/api/client';
import { SubmissionStatus } from '@/api/generated/assessment';
import type { InterviewSession } from '@/api/generated/tutoragent';
import { ResponseError } from '@/api/generated/tutoragent';
import { SpeakingPlayer } from '@/components/speaking/speaking-player';
import { EmptyState } from '@/components/ui/empty-state';
import { isInterview, isSpeakingType } from '@/lib/speaking';

/** Speaking player for Listen and Repeat / Take an Interview (docs/07-ux-ui.md §4.4 `/speak/$submissionId`). */
export const Route = createFileRoute('/_auth/_app/speak/$submissionId')({
  beforeLoad: ({ context }) => {
    if (!context.session.user.roles.includes('STUDENT')) {
      throw notFound();
    }
  },
  component: SpeakPage,
});

function SpeakPage() {
  const { t } = useTranslation();
  const { submissionId } = Route.useParams();
  const navigate = useNavigate();
  const query = useQuery({ ...submissionQuery(submissionId), staleTime: 0 });
  const itemSet = useQuery({
    ...writingItemSetQuery(query.data?.submission.itemSetId ?? 'none'),
    enabled: Boolean(query.data),
  });
  const interview = useQuery({
    queryKey: ['tutor', 'interview-session', query.data?.submission.itemSetId, submissionId],
    enabled: Boolean(query.data && isInterview(query.data.submission.taskType) && itemSet.data),
    staleTime: Infinity,
    retry: false,
    queryFn: async (): Promise<InterviewSession | null> => {
      try {
        return await api.interviewSessions.startInterviewSession({
          // Stable per submission so remounts reuse the same InterviewScript.
          idempotencyKey: submissionId,
          startInterviewSessionRequest: {
            itemSetId: query.data!.submission.itemSetId,
            weekTaskId: query.data!.submission.weekTaskId ?? null,
          },
        });
      } catch (error) {
        // 501 / 409 / unavailable audio: fall back to content payload audio (docs/12 phase 6).
        if (error instanceof ResponseError && [409, 501, 503, 404].includes(error.response.status)) {
          return null;
        }
        throw error;
      }
    },
  });

  if (query.isPending || (query.data && itemSet.isPending)) {
    return <div className="h-96 animate-pulse rounded-xl bg-surface-sunken" aria-busy="true" />;
  }
  if (query.isError || !query.data) {
    return <EmptyState title={t('speaking.notFound')} />;
  }
  const { submission, version } = query.data;
  if (!isSpeakingType(submission.taskType)) {
    return <Navigate to="/write/$submissionId" params={{ submissionId }} replace />;
  }
  const draft = currentVersionOf(submission);
  if (!draft || draft.status !== SubmissionStatus.Draft) {
    return <Navigate to="/review/submissions/$submissionId" params={{ submissionId }} replace />;
  }
  if (!itemSet.data) {
    return <EmptyState title={t('speaking.notFound')} />;
  }
  if (isInterview(submission.taskType) && interview.isPending) {
    return <div className="h-96 animate-pulse rounded-xl bg-surface-sunken" aria-busy="true" />;
  }

  return (
    <SpeakingPlayer
      submission={submission}
      version={version}
      itemSet={itemSet.data}
      interview={interview.data}
      onExit={() => void navigate({ to: submission.weekTaskId ? '/weeks' : '/practice' })}
      onSubmitted={(next) => {
        void navigate({ to: '/review/submissions/$submissionId', params: { submissionId: next.id }, replace: true });
      }}
    />
  );
}
