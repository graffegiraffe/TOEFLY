import { useTranslation } from 'react-i18next';
import { cn } from '@/lib/cn';

export type RecorderPhase =
  'idle' | 'preparing' | 'prompt-playing' | 'beep' | 'recording' | 'stopped' | 'uploading' | 'saved' | 'error';

interface RecorderProps {
  phase: RecorderPhase;
  /** Seconds left in the recording window. */
  remaining: number;
  /** Response window length in seconds (for the circular track). */
  totalSeconds: number;
  /** Live RMS 0–1 for the 32-bar waveform. */
  level: number;
  levels?: number[];
  message?: string;
  onRetry?: () => void;
}

/** Speaking Recorder (docs/07-ux-ui.md §3.8): circular timer, red pulse, waveform — no Stop button. */
export function Recorder({ phase, remaining, totalSeconds, level, levels = [], message, onRetry }: RecorderProps) {
  const { t } = useTranslation();
  const recording = phase === 'recording';
  const uploading = phase === 'uploading';
  const progress = totalSeconds > 0 ? Math.max(0, Math.min(1, remaining / totalSeconds)) : 0;
  const radius = 28;
  const circumference = 2 * Math.PI * radius;
  const bars =
    levels.length >= 32
      ? levels.slice(-32)
      : Array.from({ length: 32 }, (_, i) => levels[i] ?? (recording ? level * (0.4 + (i % 5) * 0.12) : 0.08));

  const label =
    message ??
    (phase === 'prompt-playing'
      ? t('speaking.recorder.listen')
      : phase === 'beep'
        ? t('speaking.recorder.getReady')
        : recording
          ? t('speaking.recorder.speakNow')
          : uploading
            ? t('speaking.recorder.saving')
            : phase === 'saved'
              ? t('speaking.recorder.saved')
              : phase === 'error'
                ? t('speaking.recorder.uploadFailed')
                : t('speaking.recorder.idle'));

  return (
    <div
      data-testid="speaking-recorder"
      className={cn(
        'flex flex-col gap-4 rounded-xl border bg-surface-task p-5',
        recording ? 'border-2 border-recording' : 'border-border',
      )}
      aria-live="polite"
    >
      <div className="flex items-center gap-4">
        <div
          className="relative grid size-16 place-items-center"
          role="timer"
          aria-label={t('speaking.recorder.timer')}
        >
          <svg className="absolute inset-0 size-16 -rotate-90" viewBox="0 0 64 64" aria-hidden="true">
            <circle cx="32" cy="32" r={radius} fill="none" stroke="var(--surface-sunken)" strokeWidth="4" />
            <circle
              cx="32"
              cy="32"
              r={radius}
              fill="none"
              stroke="var(--primary)"
              strokeWidth="4"
              strokeDasharray={circumference}
              strokeDashoffset={circumference * (1 - progress)}
              strokeLinecap="round"
            />
          </svg>
          <span className="font-mono text-title-3 font-semibold tabular-nums text-ink">{Math.ceil(remaining)}</span>
        </div>
        <div className="flex flex-1 flex-col gap-1">
          <p className="flex items-center gap-2 text-body font-semibold text-ink">
            {recording && (
              <span
                className="inline-block size-2.5 rounded-full bg-recording motion-safe:animate-pulse"
                aria-hidden="true"
              />
            )}
            {recording ? t('speaking.recorder.recording') : label}
          </p>
          {recording && <p className="text-caption text-ink-muted">{t('speaking.recorder.stopsAtZero')}</p>}
          {phase === 'error' && onRetry && (
            <button
              type="button"
              onClick={onRetry}
              className="self-start text-caption font-semibold text-link hover:text-link-hover"
            >
              {t('speaking.recorder.retryUpload')}
            </button>
          )}
        </div>
      </div>
      <div className="flex h-8 items-end gap-[3px]" aria-hidden="true">
        {bars.map((value, index) => (
          <span
            key={index}
            className="w-[3px] rounded-sm bg-accent"
            style={{ height: `${Math.max(12, Math.round(value * 100))}%` }}
          />
        ))}
      </div>
      {!recording && phase !== 'error' && <p className="text-caption text-ink-muted">{label}</p>}
    </div>
  );
}
