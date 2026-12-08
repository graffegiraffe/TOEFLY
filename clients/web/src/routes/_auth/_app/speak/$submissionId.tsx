import { useQuery } from '@tanstack/react-query';
import { createFileRoute, Navigate, notFound, useNavigate } from '@tanstack/react-router';
import { useTranslation } from 'react-i18next';
import { currentVersionOf, submissionQuery, writingItemSetQuery } from '@/api/assessment';
import { SubmissionStatus } from '@/api/generated/assessment';
import { interviewSessionQuery } from '@/api/tutor';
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
    ...interviewSessionQuery(submissionId, query.data?.submission.itemSetId, query.data?.submission.weekTaskId),
    enabled: Boolean(query.data && isInterview(query.data.submission.taskType) && itemSet.data),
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
