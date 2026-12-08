import { CheckCircle2, Headphones, Mic } from 'lucide-react';
import { useEffect, useEffectEvent, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { Button } from '@/components/ui/button';
import { Card } from '@/components/ui/card';

export const TRANSITION_SECONDS = 60;

interface SectionTransitionProps {
  from: string;
  to: string;
  /** Minutes of the next part, for "about N min". */
  minutes: number;
  /** Seconds the next module has left: the countdown never outlasts them. */
  left: number;
  onContinue: () => void;
}

/**
 * SectionTransition (docs/07-ux-ui.md §5.12): "Reading complete", what comes next, a hint about headphones or the
 * microphone, Continue and a visible automatic start after 60 s, the only screen between sections.
 */
export function SectionTransition({ from, to, minutes, left, onContinue }: SectionTransitionProps) {
  const { t } = useTranslation();
  const [count, setCount] = useState(() => Math.max(0, Math.min(TRANSITION_SECONDS, left)));
  const proceed = useEffectEvent(onContinue);
  useEffect(() => {
    const timer = setInterval(() => setCount((value) => Math.max(0, value - 1)), 1000);
    return () => clearInterval(timer);
  }, []);
  useEffect(() => {
    if (count <= 0) proceed();
  }, [count]);
  return (
    <div className="grid min-h-dvh place-items-center bg-canvas p-4" data-testid="section-transition">
      <Card className="flex w-full max-w-md flex-col items-center gap-4 text-center">
        <CheckCircle2 className="size-12 text-brand-accent" aria-hidden="true" />
        <h1 className="text-title-2 font-semibold text-ink">
          {t('exam.transition.complete', { section: t(`exam.section.${from}`) })}
        </h1>
        <p className="text-body text-ink">
          {t('exam.transition.next', {
            section: t(`exam.section.${to}`),
            minutes: t('exam.minutes', { count: minutes }),
          })}
        </p>
        {(to === 'LISTENING' || to === 'SPEAKING') && (
          <p className="flex items-center gap-2 text-body font-semibold text-ink">
            {to === 'LISTENING' ? (
              <Headphones className="size-5 text-brand-accent" aria-hidden="true" />
            ) : (
              <Mic className="size-5 text-brand-accent" aria-hidden="true" />
            )}
            {to === 'LISTENING' ? t('exam.transition.headphones') : t('exam.transition.microphone')}
          </p>
        )}
        <p className="text-caption text-ink-muted">{t('exam.transition.running')}</p>
        <Button onClick={onContinue} block>
          {t('exam.transition.continue')}
        </Button>
        <p aria-live="polite" className="text-caption tabular-nums text-ink-muted">
          {t('exam.transition.auto', { count })}
        </p>
      </Card>
    </div>
  );
}
