import { useState } from 'react';
import { useTranslation } from 'react-i18next';
import { cn } from '@/lib/cn';
import type { HighlightWord } from '@/lib/speaking';

interface PronunciationTextProps {
  words: readonly HighlightWord[];
  /** Fallback plain text when pronunciation words are not ready. */
  text?: string;
  onListenModel?: () => void;
  onListenYou?: (word: HighlightWord) => void;
}

/** PronunciationText (docs/07-ux-ui.md §3.14): word colours plus underline shape, never colour alone. */
export function PronunciationText({ words, text, onListenModel, onListenYou }: PronunciationTextProps) {
  const { t } = useTranslation();
  const [open, setOpen] = useState<number | null>(null);
  if (!words.length) {
    return <p className="text-body-lg leading-relaxed text-ink">{text}</p>;
  }
  return (
    <p
      className="flex flex-wrap gap-x-1.5 gap-y-2 text-body-lg leading-relaxed text-ink"
      data-testid="pronunciation-text"
    >
      {words.map((word, index) => {
        const selected = open === index;
        return (
          <span key={`${word.word}-${index}`} className="relative inline-flex flex-col items-start">
            <button
              type="button"
              onClick={() => setOpen(selected ? null : index)}
              className={cn(
                'rounded-sm px-0.5 text-left focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-focus-ring',
                word.tone === 'ok' && 'text-ink',
                word.tone === 'warn' && 'underline decoration-2 decoration-warning underline-offset-4',
                word.tone === 'bad' &&
                  'bg-danger-soft underline decoration-2 decoration-double decoration-danger underline-offset-4',
                word.tone === 'omission' && 'text-ink-subtle line-through',
                word.tone === 'insertion' && 'italic text-ink-muted',
              )}
              aria-expanded={selected}
              aria-label={
                word.accuracy !== undefined
                  ? t('speaking.review.wordAccuracy', { word: word.word, score: Math.round(word.accuracy) })
                  : word.word
              }
            >
              {word.word}
            </button>
            {selected && (
              <span
                role="dialog"
                className="absolute top-full z-10 mt-1 w-56 rounded-lg border border-border bg-surface-raised p-3 text-caption shadow-e2"
              >
                {word.accuracy !== undefined && (
                  <p className="font-semibold text-ink">
                    {t('speaking.review.accuracyValue', { score: Math.round(word.accuracy) })}
                  </p>
                )}
                {word.phonemes && word.phonemes.length > 0 && (
                  <p className="mt-1 text-ink-muted">
                    {word.phonemes
                      .filter((phoneme) => phoneme.score < 60)
                      .map((phoneme) => `/${phoneme.ipa}/`)
                      .join(' · ') || t('speaking.review.noWeakPhonemes')}
                  </p>
                )}
                <span className="mt-2 flex flex-wrap gap-2">
                  {onListenModel && (
                    <button
                      type="button"
                      className="font-semibold text-link hover:text-link-hover"
                      onClick={onListenModel}
                    >
                      {t('speaking.review.listenModel')}
                    </button>
                  )}
                  {onListenYou && (
                    <button
                      type="button"
                      className="font-semibold text-link hover:text-link-hover"
                      onClick={() => onListenYou(word)}
                    >
                      {t('speaking.review.listenYou')}
                    </button>
                  )}
                </span>
              </span>
            )}
          </span>
        );
      })}
    </p>
  );
}

interface ScoreStripProps {
  accuracy?: number | null;
  fluency?: number | null;
  completeness?: number | null;
  prosody?: number | null;
}

export function PronunciationScores({ accuracy, fluency, completeness, prosody }: ScoreStripProps) {
  const { t } = useTranslation();
  const rows: [string, number | null | undefined][] = [
    [t('speaking.review.metric.accuracy'), accuracy],
    [t('speaking.review.metric.fluency'), fluency],
    [t('speaking.review.metric.completeness'), completeness],
    [t('speaking.review.metric.prosody'), prosody],
  ];
  if (rows.every(([, value]) => value === null || value === undefined)) return null;
  return (
    <ul className="grid grid-cols-2 gap-2 sm:grid-cols-4" aria-label={t('speaking.review.metrics')}>
      {rows.map(([label, value]) => (
        <li key={label} className="rounded-lg bg-surface-sunken px-3 py-2">
          <p className="text-micro font-semibold uppercase tracking-wide text-ink-muted">{label}</p>
          <p className="text-body font-semibold tabular-nums text-ink">
            {value === null || value === undefined ? '—' : Math.round(value)}
          </p>
          <span className="mt-1 block h-1.5 overflow-hidden rounded-full bg-surface">
            <span
              className="block h-full rounded-full bg-primary"
              style={{ width: `${Math.max(0, Math.min(100, value ?? 0))}%` }}
            />
          </span>
        </li>
      ))}
    </ul>
  );
}
