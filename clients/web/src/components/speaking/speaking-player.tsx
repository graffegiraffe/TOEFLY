import { ArrowLeft, ImageIcon } from 'lucide-react';
import { useEffect, useRef, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { attachRecording, useSubmitSubmission, DraftConflictError } from '@/api/assessment';
import { uploadWithRetries } from '@/api/speech';
import { AttemptMode, type Submission } from '@/api/generated/assessment';
import type { ItemSet } from '@/api/generated/content';
import type { InterviewSession } from '@/api/generated/tutoragent';
import { newKey } from '@/api/practice';
import { useHideTutor, useTutorScreen } from '@/components/tutor/use-tutor';
import { Button } from '@/components/ui/button';
import { saveSpeakingResponses, speakingContentOf, type SpeakingItem, type StoredResponse } from '@/lib/speaking';
import { createWavRecorder, type WavRecorder } from '@/lib/wav-recorder';
import { ClipPlayer } from './clip-player';
import { PrepGate } from './prep-gate';
import { Recorder, type RecorderPhase } from './recorder';

interface SpeakingPlayerProps {
  submission: Submission;
  version: number;
  itemSet: ItemSet;
  interview?: InterviewSession | null;
  onSubmitted: (submission: Submission) => void;
  /** Leaves the player; the exam runner gives none, so there is no way back (AC-06.02.3). */
  onExit?: () => void;
  /** Consent and microphone check first; the exam runner checks once before the Speaking section. */
  gate?: boolean;
}

type Stage = 'gate' | 'intro' | 'item' | 'submitting';

/**
 * Listen and Repeat + Take an Interview player (docs/07 §5.9 items 11–12):
 * play prompt → beep → auto-record for responseSeconds → upload → attach → next → submit.
 */
export function SpeakingPlayer({
  submission,
  version,
  itemSet,
  interview,
  onSubmitted,
  onExit,
  gate = true,
}: SpeakingPlayerProps) {
  const { t } = useTranslation();
  const content = speakingContentOf(itemSet);
  const interviewMode = submission.taskType === 'TAKE_AN_INTERVIEW';
  const exam = submission.mode === AttemptMode.Exam;
  useHideTutor(exam);
  useTutorScreen(
    exam
      ? null
      : {
          type: 'SUBMISSION_DRAFT',
          ref: submission.id,
          label: t(`practice.taskType.${submission.taskType}`),
        },
  );

  const items = content.items;
  const [stage, setStage] = useState<Stage>(gate ? 'gate' : 'intro');
  const [index, setIndex] = useState(0);
  const [phase, setPhase] = useState<RecorderPhase>('idle');
  const [remaining, setRemaining] = useState(0);
  const [level, setLevel] = useState(0);
  const [levels, setLevels] = useState<number[]>([]);
  const [failed, setFailed] = useState(false);
  const [pendingBlob, setPendingBlob] = useState<{ blob: Blob; durationMs: number; item: SpeakingItem } | null>(null);
  const [promptToken, setPromptToken] = useState(0);
  const recorder = useRef<WavRecorder | null>(null);
  const busy = useRef(false);
  const etagRef = useRef(version);
  const responsesRef = useRef<StoredResponse[]>([]);
  const itemsRef = useRef(items);
  const onSubmittedRef = useRef(onSubmitted);
  const submit = useSubmitSubmission(submission.id);
  const submitMutate = useRef(submit.mutateAsync);
  const submitKey = useRef(newKey());
  const item = items[index];
  const total = items.length;

  useEffect(() => {
    itemsRef.current = items;
    onSubmittedRef.current = onSubmitted;
    submitMutate.current = submit.mutateAsync;
  }, [items, onSubmitted, submit.mutateAsync]);

  const promptUrl = interviewMode
    ? (interview?.questions.find((q) => q.ordinal === item?.ordinal)?.audioUrl ?? item?.audio?.url)
    : item?.audio?.url;
  const responseSeconds = interviewMode
    ? (interview?.questions.find((q) => q.ordinal === item?.ordinal)?.responseSeconds ?? item?.responseSeconds ?? 45)
    : (item?.responseSeconds ?? 10);

  useEffect(() => {
    return () => {
      void recorder.current?.close();
      recorder.current = null;
    };
  }, []);

  const ensureRecorder = async () => {
    if (!recorder.current) recorder.current = await createWavRecorder();
    return recorder.current;
  };

  const finish = async () => {
    setStage('submitting');
    try {
      onSubmittedRef.current(await submitMutate.current(submitKey.current));
    } catch {
      setFailed(true);
      setStage('item');
      setPhase('error');
      busy.current = false;
    }
  };

  const persist = async (blob: Blob, durationMs: number, current: SpeakingItem) => {
    setPhase('uploading');
    try {
      const uploaded = await uploadWithRetries(blob, durationMs);
      const nextVersion = await attachRecording(submission.id, etagRef.current, current.itemId, uploaded.recordingId);
      etagRef.current = nextVersion;
      const nextResponses = [
        ...responsesRef.current.filter((row) => row.itemId !== current.itemId),
        { itemId: current.itemId, ordinal: current.ordinal, recordingId: uploaded.recordingId },
      ];
      responsesRef.current = nextResponses;
      saveSpeakingResponses(submission.id, nextResponses);
      setPhase('saved');
      setPendingBlob(null);
      busy.current = false;
      const nextIndex = itemsRef.current.findIndex((entry) => entry.itemId === current.itemId) + 1;
      if (nextIndex < itemsRef.current.length) {
        setIndex(nextIndex);
      } else {
        await finish();
      }
    } catch (error) {
      busy.current = false;
      if (error instanceof DraftConflictError) {
        setFailed(true);
        setPhase('error');
        return;
      }
      setPhase('error');
    }
  };

  const capture = async (current: SpeakingItem, seconds: number) => {
    if (busy.current) return;
    busy.current = true;
    let tick = 0;
    try {
      setFailed(false);
      setPendingBlob(null);
      setLevels([]);
      setLevel(0);
      setPhase('beep');
      setRemaining(seconds);
      const device = await ensureRecorder();
      const collected: number[] = [];
      const recording = await device.record(seconds * 1000, {
        onCaptureStart: () => {
          setPhase('recording');
          tick = window.setInterval(() => {
            setRemaining((value) => Math.max(0, value - 0.1));
          }, 100);
        },
        onLevel: (rms) => {
          setLevel(rms);
          collected.push(rms);
          setLevels(collected.slice(-64));
        },
      });
      window.clearInterval(tick);
      setRemaining(0);
      setPhase('stopped');
      setPendingBlob({ blob: recording.blob, durationMs: recording.durationMs, item: current });
      await persist(recording.blob, recording.durationMs, current);
    } catch {
      window.clearInterval(tick);
      busy.current = false;
      setPhase('error');
      setFailed(true);
    }
  };

  useEffect(() => {
    if (stage !== 'item' || !item) return;
    const current = item;
    const url = promptUrl;
    const seconds = responseSeconds;
    const handle = window.setTimeout(() => {
      setFailed(false);
      setPendingBlob(null);
      setLevels([]);
      setLevel(0);
      setRemaining(seconds);
      setPhase('prompt-playing');
      setPromptToken((value) => value + 1);
      if (!url) {
        window.setTimeout(() => void capture(current, seconds), 400);
      }
    }, 0);
    return () => window.clearTimeout(handle);
    // Restart only when the active sentence changes.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [stage, index, item?.itemId]);

  if (stage === 'gate') {
    return (
      <div className="mx-auto flex max-w-2xl flex-col gap-6 py-6">
        <ExitLink onExit={onExit} />
        <PrepGate onReady={() => setStage('intro')} />
      </div>
    );
  }

  if (stage === 'intro') {
    const scenario = interview?.scenario.text ?? content.stimulus.scenario;
    const scenarioAudio = interview?.scenario.audioUrl ?? content.stimulus.scenarioAudio?.url;
    return (
      <div className="mx-auto flex max-w-2xl flex-col gap-6 py-6">
        <ExitLink onExit={onExit} />
        <header className="flex flex-col gap-2">
          <p className="text-caption font-semibold uppercase tracking-wide text-ink-muted">
            {t(`practice.taskType.${submission.taskType}`)}
          </p>
          <h1 className="text-title-1 font-semibold tracking-tight text-ink">{itemSet.topic}</h1>
        </header>
        <div className="overflow-hidden rounded-xl border border-border bg-surface-sunken">
          {content.stimulus.imageUrl ? (
            <img src={content.stimulus.imageUrl} alt="" className="aspect-video w-full object-cover" />
          ) : (
            <div className="flex aspect-video w-full flex-col items-center justify-center gap-2 text-ink-muted">
              <ImageIcon className="size-10" aria-hidden="true" />
              <p className="text-caption">{t('speaking.player.scenePlaceholder')}</p>
            </div>
          )}
        </div>
        {scenario && <p className="text-body-lg text-ink">{scenario}</p>}
        {scenarioAudio && <ClipPlayer src={scenarioAudio} label={t('speaking.player.playScenario')} />}
        <p className="text-caption text-ink-muted">
          {interviewMode
            ? t('speaking.player.interviewHint', { count: total })
            : t('speaking.player.repeatHint', { count: total })}
        </p>
        <Button
          onClick={() => {
            if (!items.length) return;
            setStage('item');
          }}
          disabled={!items.length}
        >
          {t('speaking.player.start')}
        </Button>
        {!items.length && (
          <p role="alert" className="text-body text-danger">
            {t('speaking.player.noItems')}
          </p>
        )}
      </div>
    );
  }

  return (
    <div className="mx-auto flex max-w-2xl flex-col gap-6 py-6" data-testid="speaking-player">
      <div className="flex items-center justify-between gap-3">
        <ExitLink onExit={onExit} />
        <p className="text-caption font-semibold text-ink-muted">
          {interviewMode
            ? t('speaking.player.questionProgress', { current: index + 1, total })
            : t('speaking.player.sentenceProgress', { current: index + 1, total })}
        </p>
      </div>

      {phase === 'prompt-playing' && item && (
        <ClipPlayer
          key={`${item.itemId}-${promptToken}`}
          src={promptUrl}
          label={interviewMode ? t('speaking.player.playQuestion') : t('speaking.player.playSentence')}
          autoPlay
          onEnded={() => void capture(item, responseSeconds)}
        />
      )}

      <Recorder
        phase={phase}
        remaining={remaining}
        totalSeconds={responseSeconds}
        level={level}
        levels={levels}
        onRetry={() => {
          if (pendingBlob) void persist(pendingBlob.blob, pendingBlob.durationMs, pendingBlob.item);
          else if (item) void capture(item, responseSeconds);
        }}
      />

      {(failed || submit.isError) && (
        <p role="alert" className="text-body text-danger">
          {t('speaking.player.error')}
        </p>
      )}
      {stage === 'submitting' && <p className="text-body text-ink-muted">{t('speaking.player.submitting')}</p>}
    </div>
  );
}

function ExitLink({ onExit }: { onExit?: () => void }) {
  const { t } = useTranslation();
  if (!onExit) return null;
  return (
    <button
      type="button"
      onClick={onExit}
      className="inline-flex items-center gap-1 self-start text-caption font-semibold text-link hover:text-link-hover"
    >
      <ArrowLeft className="size-4" aria-hidden="true" />
      {t('speaking.player.back')}
    </button>
  );
}
