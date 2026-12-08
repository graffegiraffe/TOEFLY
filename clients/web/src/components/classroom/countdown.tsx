import { Timer } from 'lucide-react';
import { useEffect, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { cn } from '@/lib/cn';
import { countdownTone, formatCountdown } from '@/lib/classroom';

/** The current time, refreshed every `intervalMs`. */
export function useNow(intervalMs = 1000): number {
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    const timer = window.setInterval(() => setNow(Date.now()), intervalMs);
    return () => window.clearInterval(timer);
  }, [intervalMs]);
  return now;
}

/** "Auto-publishes in 31:12:40"; warning colour under 6 hours (docs/07 §5.23, AC-23.02.1). */
export function AutoPublishCountdown({ deadline, compact = false }: { deadline: Date; compact?: boolean }) {
  const { t } = useTranslation();
  const now = useNow();
  const left = deadline.getTime() - now;
  const tone = countdownTone(left);
  return (
    <span
      className={cn(
        'inline-flex items-center gap-1 rounded-full px-2 py-0.5 text-caption font-semibold tabular-nums',
        tone === 'warning' ? 'bg-warning-soft text-warning' : 'bg-accent-soft text-accent-on-soft',
      )}
      data-tone={tone}
    >
      <Timer className="size-3.5" aria-hidden="true" />
      {compact ? formatCountdown(left) : t('classroom.autoPublishesIn', { time: formatCountdown(left) })}
    </span>
  );
}
