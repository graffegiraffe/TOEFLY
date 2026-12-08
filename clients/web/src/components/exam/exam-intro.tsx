import { useQuery } from '@tanstack/react-query';
import { Link, useNavigate } from '@tanstack/react-router';
import { BookOpen, Check, Headphones, Mic, PenLine, Volume2, VolumeX, type LucideIcon } from 'lucide-react';
import { useEffect, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { ExamKind } from '@/api/generated/mockexam';
import { activeExamQuery, ExamProblemError, useStartExam } from '@/api/mockexam';
import { Button, buttonClass } from '@/components/ui/button';
import { Card } from '@/components/ui/card';
import { EXAM_SECTIONS, SECTION_MINUTES, type ExamKindName } from '@/lib/exam';
import { micCheck, playBeep } from '@/lib/wav-recorder';

const SECTION_ICON: Record<string, LucideIcon> = {
  READING: BookOpen,
  LISTENING: Headphones,
  WRITING: PenLine,
  SPEAKING: Mic,
};

const MOCK_RULES = ['strict', 'noBack', 'audioOnce', 'noSpellcheck', 'autoRecord', 'noTutor'] as const;

type MicState = 'idle' | 'recording' | 'ok' | 'denied' | 'failed';

interface ExamIntroProps {
  kind: ExamKindName;
  /** WeekTask MOCK_EXAM the exam closes (decision 6); none for the diagnostic and off-schedule exams. */
  weekTaskId?: string;
}

/**
 * Diagnostic intro (docs/07-ux-ui.md §5.4) and mock exam intro (§5.12, AC-12.02.1): sections with their time, the
 * rules, what is needed, a sound and microphone check, then the session starts and the runner opens full screen.
 */
export function ExamIntro({ kind, weekTaskId }: ExamIntroProps) {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const diagnostic = kind === 'DIAGNOSTIC';
  const active = useQuery(activeExamQuery);
  const start = useStartExam();
  const [ready, setReady] = useState(diagnostic);
  const [sound, setSound] = useState(false);
  const [mic, setMic] = useState<MicState>('idle');
  const [preview, setPreview] = useState<string | null>(null);
  useEffect(() => () => void (preview && URL.revokeObjectURL(preview)), [preview]);

  const open = (sessionId: string, of: string) =>
    void navigate({
      to: of === 'DIAGNOSTIC' ? '/diagnostic/$sessionId' : '/exams/$sessionId',
      params: { sessionId },
    });

  const testSound = async () => {
    try {
      const context = new AudioContext();
      await playBeep(context);
      await context.close();
    } catch {
      // no audio output: the learner will hear nothing and can check the device
    }
    setSound(true);
  };

  const testMic = async () => {
    setMic('recording');
    setPreview(null);
    try {
      const result = await micCheck(3);
      setPreview(result.url);
      setMic('ok');
    } catch (error) {
      const name = error instanceof DOMException ? error.name : '';
      setMic(name === 'NotAllowedError' || name === 'PermissionDeniedError' ? 'denied' : 'failed');
    }
  };

  const begin = () => {
    // docs/07 §5.12: the web offers full screen; the request must come from the click itself
    void document.documentElement.requestFullscreen?.().catch(() => undefined);
    start.mutate(
      { kind: diagnostic ? ExamKind.Diagnostic : ExamKind.MockExam, weekTaskId },
      { onSuccess: ({ sessionId }) => open(sessionId, kind) },
    );
  };

  const problem = start.error instanceof ExamProblemError ? start.error : null;
  const running = active.data;
  const minutes = SECTION_MINUTES[kind];

  return (
    <div className="mx-auto flex max-w-2xl flex-col gap-6" data-testid="exam-intro">
      <header className="flex flex-col gap-2">
        <h1 className="text-title-1 font-semibold tracking-tight text-ink">
          {diagnostic ? t('exam.intro.diagnosticTitle') : t('exam.intro.mockTitle')}
        </h1>
        <p className="text-body-lg text-ink-muted">
          {diagnostic ? t('exam.intro.diagnosticText') : t('exam.intro.mockText')}
        </p>
      </header>

      {running && (
        <Card className="flex flex-col gap-3 border-brand-accent sm:flex-row sm:items-center" data-testid="exam-resume">
          <div className="flex-1">
            <h2 className="text-title-3 font-semibold text-ink">
              {t('exam.intro.resumeTitle', { kind: t(`exam.kind.${running.kind}`).toLowerCase() })}
            </h2>
            <p className="text-body text-ink-muted">{t('exam.intro.resumeText')}</p>
          </div>
          <Button onClick={() => open(running.sessionId, running.kind)}>{t('exam.intro.resume')}</Button>
        </Card>
      )}

      <Card className="flex flex-col gap-3">
        <h2 className="text-caption font-semibold uppercase tracking-wide text-ink-muted">
          {t('exam.intro.sections')}
        </h2>
        <ul className="flex flex-col gap-2">
          {EXAM_SECTIONS.map((section) => {
            const Icon = SECTION_ICON[section]!;
            return (
              <li key={section} className="flex items-center gap-3">
                <span className="grid size-9 place-items-center rounded-lg bg-accent-soft text-accent-on-soft">
                  <Icon className="size-4" aria-hidden="true" />
                </span>
                <span className="flex-1 font-semibold text-ink">{t(`exam.section.${section}`)}</span>
                <span className="text-caption text-ink-muted">{t('exam.minutes', { count: minutes[section] })}</span>
              </li>
            );
          })}
        </ul>
      </Card>

      {!diagnostic && (
        <Card className="flex flex-col gap-3">
          <h2 className="text-caption font-semibold uppercase tracking-wide text-ink-muted">{t('exam.intro.rules')}</h2>
          <ul className="flex flex-col gap-2">
            {MOCK_RULES.map((rule) => (
              <li key={rule} className="flex items-start gap-2 text-body text-ink">
                <Check className="mt-0.5 size-4 flex-none text-brand-accent" aria-hidden="true" />
                {t(`exam.intro.rule.${rule}`)}
              </li>
            ))}
          </ul>
        </Card>
      )}

      <Card className="flex flex-col gap-4">
        <h2 className="text-caption font-semibold uppercase tracking-wide text-ink-muted">{t('exam.intro.needs')}</h2>
        <ul className="flex flex-wrap gap-2">
          {(
            [
              ['headphones', Headphones],
              ['quiet', VolumeX],
              ['mic', Mic],
            ] as const
          ).map(([need, Icon]) => (
            <li
              key={need}
              className="inline-flex items-center gap-1.5 rounded-full bg-surface-sunken px-3 py-1 text-caption font-semibold text-ink"
            >
              <Icon className="size-4" aria-hidden="true" />
              {t(`exam.intro.need.${need}`)}
            </li>
          ))}
        </ul>
        <h3 className="text-body font-semibold text-ink">{t('exam.intro.checks')}</h3>
        <div className="flex flex-wrap gap-2">
          <Button variant="secondary" onClick={() => void testSound()}>
            <Volume2 className="size-4" aria-hidden="true" />
            {t('exam.intro.testSound')}
          </Button>
          <Button variant="secondary" onClick={() => void testMic()} disabled={mic === 'recording'}>
            <Mic className="size-4" aria-hidden="true" />
            {mic === 'recording' ? t('exam.intro.micRecording') : t('exam.intro.testMic')}
          </Button>
        </div>
        <div aria-live="polite" className="flex flex-col gap-2 text-caption">
          {sound && <p className="text-ink-muted">{t('exam.intro.soundPlayed')}</p>}
          {mic === 'ok' && <p className="font-semibold text-success">{t('exam.intro.micOk')}</p>}
          {preview && (
            <audio controls src={preview} className="w-full" aria-label={t('exam.intro.micPreview')}>
              <track kind="captions" />
            </audio>
          )}
          {mic === 'denied' && <p className="text-danger">{t('exam.intro.micDenied')}</p>}
          {mic === 'failed' && <p className="text-danger">{t('exam.intro.micFailed')}</p>}
          {diagnostic && (mic === 'denied' || mic === 'failed') && (
            <p className="text-ink-muted">{t('exam.intro.micDiagnosticHint')}</p>
          )}
        </div>
      </Card>

      {!diagnostic && (
        <label className="flex items-center gap-3 text-body font-semibold text-ink">
          <input
            type="checkbox"
            className="size-4 accent-brand-accent"
            checked={ready}
            onChange={(event) => setReady(event.target.checked)}
          />
          {t('exam.intro.ready')}
        </label>
      )}

      {problem && (
        <p role="alert" className="text-body text-danger">
          {problem.status === 403
            ? t('exam.intro.paywall')
            : problem.code === 'exam-pool-exhausted'
              ? t('exam.intro.poolExhausted')
              : t('exam.intro.startError')}
        </p>
      )}
      {start.isError && !problem && (
        <p role="alert" className="text-body text-danger">
          {t('exam.intro.startError')}
        </p>
      )}

      <div className="flex flex-wrap justify-end gap-2">
        {diagnostic && (
          <Link to="/" className={buttonClass('ghost')}>
            {t('exam.intro.skip')}
          </Link>
        )}
        <Button onClick={begin} disabled={!ready || start.isPending || Boolean(running)}>
          {diagnostic ? t('exam.intro.diagnosticStart') : t('exam.intro.mockStart')}
        </Button>
      </div>
    </div>
  );
}
