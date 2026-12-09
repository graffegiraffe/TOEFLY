import { useQuery } from '@tanstack/react-query';
import { useState } from 'react';
import { createFileRoute, Link, notFound } from '@tanstack/react-router';
import { ArrowLeft } from 'lucide-react';
import { useTranslation } from 'react-i18next';
import { submissionQuery, writingItemSetQuery } from '@/api/assessment';
import { CommentTargetType, type CommentAnchor } from '@/api/generated/classroom';
import { SubmissionStatus } from '@/api/generated/assessment';
import { CommentsPanel } from '@/components/classroom/comments-panel';
import { WorkspaceGate } from '@/components/classroom/workspace-gate';
import { Card } from '@/components/ui/card';
import { EmptyState } from '@/components/ui/empty-state';
import { AnnotatedEssay } from '@/components/writing/annotated-essay';
import { reviewComments } from '@/components/writing/comments';
import { anchorOf, isTutor } from '@/lib/classroom';

export const Route = createFileRoute('/_auth/_app/tutor/students/$studentId/submissions/$submissionId')({
  beforeLoad: ({ context }) => {
    if (!isTutor(context.session.user.roles)) {
      throw notFound();
    }
  },
  component: () => <WorkspaceGate>{() => <TutorSubmission />}</WorkspaceGate>,
});

/**
 * A student's Writing work as the tutor sees it (AC-22.06.2): text, AI score and comments, and the comment threads
 * with the student (EP-25). A selected passage of the essay becomes the anchor of the next thread (AC-25.01.1).
 * Threads attach to the submission id (`SUBMISSION_VERSION`): the assessment API has no id per version (docs/12,
 * stage 10, decision 6).
 */
function TutorSubmission() {
  const { t } = useTranslation();
  const [anchor, setAnchor] = useState<CommentAnchor | null>(null);
  const { studentId, submissionId } = Route.useParams();
  const query = useQuery(submissionQuery(submissionId));
  const itemSet = useQuery({
    ...writingItemSetQuery(query.data?.submission.itemSetId ?? 'none'),
    enabled: Boolean(query.data),
  });
  if (query.isPending) {
    return <div className="h-96 animate-pulse rounded-xl bg-surface-sunken" aria-busy="true" />;
  }
  if (query.isError) {
    return <EmptyState title={t('classroom.student.notYours')} />;
  }
  const { submission } = query.data;
  const versions = submission.versions
    .filter((version) => version.status !== SubmissionStatus.Draft)
    .sort((a, b) => a.versionNo - b.versionNo);
  const selected = versions[versions.length - 1];
  return (
    <div className="flex flex-col gap-6">
      <Link
        to="/tutor/students/$studentId"
        params={{ studentId }}
        className="inline-flex items-center gap-1 self-start text-caption font-semibold text-link hover:text-link-hover"
      >
        <ArrowLeft className="size-4" aria-hidden="true" />
        {t('classroom.student.back')}
      </Link>
      <header>
        <h1 className="text-title-1 font-semibold tracking-tight text-ink">
          {itemSet.data?.topic
            ? `${t(`practice.taskType.${submission.taskType}`)}: ${itemSet.data.topic}`
            : t(`practice.taskType.${submission.taskType}`)}
        </h1>
        {selected && (
          <p className="text-body text-ink-muted">
            {t('classroom.student.attempt', { number: selected.versionNo })}
            {selected.effectiveScore != null &&
              ` · ${t('classroom.student.score', { score: selected.effectiveScore })}`}
          </p>
        )}
      </header>
      {selected ? (
        <Card
          onMouseUp={() => {
            const picked = anchorOf(selected.text, window.getSelection()?.toString() ?? '');
            if (picked) setAnchor(picked);
          }}
        >
          <AnnotatedEssay text={selected.text} comments={reviewComments(selected)} />
        </Card>
      ) : (
        <EmptyState title={t('classroom.student.noSubmissions')} />
      )}
      <CommentsPanel
        targetType={CommentTargetType.SubmissionVersion}
        targetId={submission.id}
        studentId={studentId}
        anchor={anchor}
        onClearAnchor={() => setAnchor(null)}
        anchorHint={t('classroom.comments.selectHint')}
      />
    </div>
  );
}
