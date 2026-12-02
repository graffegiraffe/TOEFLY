import { Pause, Play } from 'lucide-react';
import { useEffect, useRef, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { Button } from '@/components/ui/button';

interface ClipPlayerProps {
  src?: string | null;
  label: string;
  autoPlay?: boolean;
  onEnded?: () => void;
  disabled?: boolean;
}

/** Compact play control for stimulus / model / own answer clips. */
export function ClipPlayer({ src, label, autoPlay, onEnded, disabled }: ClipPlayerProps) {
  const { t } = useTranslation();
  const audio = useRef<HTMLAudioElement>(null);
  const [playing, setPlaying] = useState(false);
  const [failed, setFailed] = useState(false);
  const missing = !src || failed;

  useEffect(() => {
    if (!src || !autoPlay || failed) return;
    void audio.current?.play().catch(() => setFailed(true));
  }, [src, autoPlay, failed]);

  if (missing) {
    return (
      <p className="rounded-lg border border-border bg-warning-soft px-3 py-2 text-caption text-ink">
        {t('speaking.audioUnavailable')}
      </p>
    );
  }

  return (
    <div className="inline-flex items-center gap-2">
      <audio
        key={src}
        ref={audio}
        src={src}
        preload="auto"
        onPlay={() => setPlaying(true)}
        onPause={() => setPlaying(false)}
        onEnded={() => {
          setPlaying(false);
          onEnded?.();
        }}
        onError={() => {
          setFailed(true);
          onEnded?.();
        }}
      />
      <Button
        variant="secondary"
        disabled={disabled}
        onClick={() => {
          if (playing) audio.current?.pause();
          else void audio.current?.play().catch(() => setFailed(true));
        }}
        aria-label={label}
      >
        {playing ? <Pause className="size-4" aria-hidden="true" /> : <Play className="size-4" aria-hidden="true" />}
        {label}
      </Button>
    </div>
  );
}
