import { useQuery } from '@tanstack/react-query';
import { useNavigate } from '@tanstack/react-router';
import { AlertTriangle, Hourglass, MessageCircle } from 'lucide-react';
import { useEffect, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { createSubmission, useSubmissionEvents } from '@/api/assessment';
import { pronunciationQuery, recordingQuery, transcriptionQuery } from '@/api/speech';
import { AttemptMode, SubmissionStatus, type Submission, type SubmissionVersion } from '@/api/generated/assessment';
import type { ItemSet } from '@/api/generated/content';
import { useTutor } from '@/components/tutor/use-tutor';
import { Button } from '@/components/ui/button';
import { Card } from '@/components/ui/card';
import { EmptyState } from '@/components/ui/empty-state';
import { RubricScore, RubricScoreSkeleton } from '@/components/writing/rubric-score';
import {
  highlightWords,
  loadSpeakingResponses,
  speakingContentOf,
  weakPhonemes,
  type SpeakingItem,
  type StoredResponse,
} from '@/lib/speaking';
import { ClipPlayer } from './clip-player';
import { PronunciationScores, PronunciationText } from './pronunciation-text';

const SLOW_MS = 60_000;
const CHECKING = new Set<string>([SubmissionStatus.Submitted, SubmissionStatus.Evaluating]);
const EVALUATED = new Set<string>([SubmissionStatus.Evaluated, SubmissionStatus.TutorReviewed]);

interface SpeakingReviewProps {
  submission: Submission;
  selected: SubmissionVersion;
  itemSet: ItemSet | undefined;
}

/** Speaking review (docs/07-ux-ui.md §5.10): rubric + per-item PronunciationText, Model/You players. */
export function SpeakingReview({ submission, selected, itemSet }: SpeakingReviewProps) {
  const { t } = useTranslation();
  const checking = CHECKING.has(selected.status);
  const deferred = selected.status === SubmissionStatus.EvaluationDeferred;
  useSubmissionEvents(submission.id, checking || deferred);
  const slow = useSlow(checking, selected.submittedAt ?? undefined);
  const content = speakingContentOf(itemSet);
  const responses = loadSpeakingResponses(submission.id);
  const { openTutor } = useTutor();
  const evaluation = selected.tutorEvaluation ?? selected.evaluation;

  return (
    <div className="flex flex-col gap-6" data-testid="speaking-review">
      {deferred && (
        <div role="status" className="flex items-start gap-3 rounded-xl bg-warning-soft px-4 py-3 text-body text-ink">
          <AlertTriangle className="mt-0.5 size-5 flex-none text-warning" aria-hidden="true" />
          <p>{t('writing.review.deferred')}</p>
        </div>
      )}

      {checking && <RubricScoreSkeleton slow={slow} />}
      {!checking && !deferred && evaluation && (
        <RubricScore
          score={selected.effectiveScore ?? evaluation.finalScore}
          taskType={submission.taskType}
          criteria={evaluation.criteria}
          tutorScore={selected.tutorEvaluation ? selected.tutorEvaluation.finalScore : null}
        />
      )}
      {!checking && !deferred && !evaluation && <EmptyState title={t('writing.review.noEvaluation')} />}

      {evaluation && (evaluation.strengths.length > 0 || evaluation.priorities.length > 0) && (
        <div className="grid gap-4 md:grid-cols-2">
          <Summary title={t('writing.review.whatWorked')} items={evaluation.strengths} />
          <Summary title={t('writing.review.whatToFix')} items={evaluation.priorities} />
        </div>
      )}

      {checking || deferred ? (
        <Card className="flex items-center gap-3 p-5 text-body text-ink-muted">
          {checking && <Hourglass className="size-5" aria-hidden="true" />}
          {t('speaking.review.waitingItems')}
        </Card>
      ) : (
        <ol className="flex flex-col gap-4">
          {content.items.map((item) => (
            <li key={item.itemId}>
              <ItemReview
                item={item}
                response={responses.find((row) => row.itemId === item.itemId)}
                interview={submission.taskType === 'TAKE_AN_INTERVIEW'}
              />
            </li>
          ))}
        </ol>
      )}

      {!responses.length && EVALUATED.has(selected.status) && (
        <p className="text-caption text-ink-muted">{t('speaking.review.noLocalRecordings')}</p>
      )}

      <div className="flex flex-wrap gap-3">
        {EVALUATED.has(selected.status) && submission.mode !== AttemptMode.Exam && (
          <PracticeAgain itemSetId={submission.itemSetId} />
        )}
        {EVALUATED.has(selected.status) && (
          <Button
            variant="secondary"
            onClick={() =>
              openTutor({
                type: 'SUBMISSION_REVIEW',
                ref: submission.id,
                label: t(`practice.taskType.${submission.taskType}`),
              })
            }
          >
            <MessageCircle className="size-4" aria-hidden="true" />
            {t('review.askTutor')}
          </Button>
        )}
      </div>
    </div>
  );
}

function PracticeAgain({ itemSetId }: { itemSetId: string }) {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const [state, setState] = useState<'idle' | 'pending' | 'error'>('idle');
  return (
    <Button
      disabled={state === 'pending'}
      onClick={() => {
        setState('pending');
        createSubmission(itemSetId).then(
          (next) => void navigate({ to: '/speak/$submissionId', params: { submissionId: next.id } }),
          () => setState('error'),
        );
      }}
    >
      {t('speaking.review.practiceAgain')}
    </Button>
  );
}

function ItemReview({
  item,
  response,
  interview,
}: {
  item: SpeakingItem;
  response: StoredResponse | undefined;
  interview: boolean;
}) {
  const { t } = useTranslation();
  const recordingId = response?.recordingId;
  const pronunciation = useQuery({
    ...pronunciationQuery(recordingId ?? 'none'),
    enabled: Boolean(recordingId),
  });
  const transcription = useQuery({
    ...transcriptionQuery(recordingId ?? 'none'),
    enabled: Boolean(recordingId),
  });
  const recording = useQuery({
    ...recordingQuery(recordingId ?? 'none'),
    enabled: Boolean(recordingId),
  });
  const words = highlightWords(pronunciation.data?.words);
  const phonemes = weakPhonemes(words);
  const displayText = interview ? (transcription.data?.text ?? item.text) : item.text;

  return (
    <Card className="flex flex-col gap-4 p-5" data-testid={`speaking-item-${item.ordinal}`}>
      <header className="flex flex-wrap items-center justify-between gap-2">
        <h3 className="text-body font-semibold text-ink">
          {interview
            ? t('speaking.review.question', { n: item.ordinal })
            : t('speaking.review.sentence', { n: item.ordinal })}
        </h3>
        <div className="flex flex-wrap gap-2">
          <ClipPlayer src={item.audio?.url ?? item.modelAnswer?.audio?.url} label={t('speaking.review.model')} />
          <ClipPlayer src={recording.data?.audioUrl} label={t('speaking.review.you')} />
        </div>
      </header>
      {interview && item.text && <p className="text-body text-ink-muted">{item.text}</p>}
      <PronunciationScores
        accuracy={pronunciation.data?.accuracy}
        fluency={pronunciation.data?.fluency}
        completeness={pronunciation.data?.completeness}
        prosody={pronunciation.data?.prosody}
      />
      <PronunciationText words={words} text={displayText} />
      {phonemes.length > 0 && (
        <p className="text-caption text-ink-muted">
          {t('speaking.review.sounds', { list: phonemes.map((ipa) => `/${ipa}/`).join(', ') })}
        </p>
      )}
      {pronunciation.data?.status === 'UNAVAILABLE' && (
        <p className="text-caption text-warning">{t('speaking.review.pronunciationUnavailable')}</p>
      )}
      {interview && item.modelAnswer?.text && (
        <details className="rounded-lg border border-border bg-surface p-3">
          <summary className="cursor-pointer text-caption font-semibold text-ink">
            {t('speaking.review.sampleAnswer')}
          </summary>
          <p className="mt-2 whitespace-pre-wrap text-body text-ink">{item.modelAnswer.text}</p>
          {item.modelAnswer.audio?.url && (
            <div className="mt-2">
              <ClipPlayer src={item.modelAnswer.audio.url} label={t('speaking.review.playSample')} />
            </div>
          )}
        </details>
      )}
    </Card>
  );
}

function Summary({ title, items }: { title: string; items: string[] }) {
  return (
    <Card className="flex flex-col gap-2 p-5">
      <h2 className="text-body font-semibold text-ink">{title}</h2>
      <ul className="flex list-disc flex-col gap-1 pl-5 text-body text-ink">
        {items.map((item) => (
          <li key={item}>{item}</li>
        ))}
      </ul>
    </Card>
  );
}

function useSlow(active: boolean, since: Date | undefined): boolean {
  const [opened] = useState(() => Date.now());
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    if (!active) return;
    const timer = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(timer);
  }, [active]);
  const start = since ? since.getTime() : opened;
  return active && now - start > SLOW_MS;
}
