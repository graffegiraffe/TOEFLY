import { useQuery } from '@tanstack/react-query';
import { Mic, ShieldCheck } from 'lucide-react';
import { useState } from 'react';
import { useTranslation } from 'react-i18next';
import { ConsentType } from '@/api/generated';
import { consentsQuery, useRecordConsent } from '@/api/queries';
import { Button } from '@/components/ui/button';
import { Card } from '@/components/ui/card';
import { micCheck, supportsSpeakingRecording } from '@/lib/wav-recorder';

interface PrepGateProps {
  onReady: () => void;
  /** Offered when the microphone is refused or missing, e.g. «Skip speaking» in the diagnostic (AC-03.01.4). */
  skip?: { label: string; onSkip: () => void };
}

type MicState = 'idle' | 'checking' | 'ok' | 'denied' | 'failed';

/**
 * Consent VOICE_RECORDINGS + mic check + AudioWorklet support before any Speaking recording
 * (docs/12 phase 6, docs/07 §3.8, AC-10.03.5).
 */
export function PrepGate({ onReady, skip }: PrepGateProps) {
  const { t } = useTranslation();
  const consents = useQuery(consentsQuery);
  const record = useRecordConsent();
  const voice = consents.data?.items.find((item) => item.consentType === ConsentType.VoiceRecordings);
  const granted = Boolean(voice?.granted);
  const supported = supportsSpeakingRecording();
  const [mic, setMic] = useState<MicState>('idle');
  const [preview, setPreview] = useState<string | null>(null);

  const runMicCheck = async () => {
    setMic('checking');
    if (preview) URL.revokeObjectURL(preview);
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

  if (!supported) {
    return (
      <Card className="flex max-w-xl flex-col gap-3 p-6" data-testid="speaking-unsupported">
        <h2 className="text-title-2 font-semibold text-ink">{t('speaking.gate.unsupportedTitle')}</h2>
        <p className="text-body text-ink-muted">{t('speaking.gate.unsupportedBody')}</p>
        {skip && (
          <Button variant="secondary" onClick={skip.onSkip}>
            {skip.label}
          </Button>
        )}
      </Card>
    );
  }

  return (
    <Card className="flex max-w-xl flex-col gap-5 p-6" data-testid="speaking-prep-gate">
      <header className="flex flex-col gap-1">
        <h2 className="text-title-2 font-semibold text-ink">{t('speaking.gate.title')}</h2>
        <p className="text-body text-ink-muted">{t('speaking.gate.subtitle')}</p>
      </header>

      <section className="flex flex-col gap-3 rounded-xl border border-border bg-surface p-4">
        <div className="flex items-start gap-3">
          <ShieldCheck className="mt-0.5 size-5 text-primary" aria-hidden="true" />
          <div className="flex-1">
            <h3 className="text-body font-semibold text-ink">{t('speaking.gate.consentTitle')}</h3>
            <p className="mt-1 text-caption text-ink-muted">{t('speaking.gate.consentBody')}</p>
          </div>
        </div>
        {!granted ? (
          <Button
            onClick={() => record.mutate({ consentType: ConsentType.VoiceRecordings, granted: true })}
            disabled={record.isPending}
          >
            {t('speaking.gate.allowRecordings')}
          </Button>
        ) : (
          <p className="text-caption font-semibold text-success">{t('speaking.gate.consentGranted')}</p>
        )}
        {record.isError && <p className="text-caption text-danger">{t('errors.generic')}</p>}
      </section>

      <section className="flex flex-col gap-3 rounded-xl border border-border bg-surface p-4">
        <div className="flex items-start gap-3">
          <Mic className="mt-0.5 size-5 text-primary" aria-hidden="true" />
          <div className="flex-1">
            <h3 className="text-body font-semibold text-ink">{t('speaking.gate.micTitle')}</h3>
            <p className="mt-1 text-caption text-ink-muted">{t('speaking.gate.micBody')}</p>
          </div>
        </div>
        <Button variant="secondary" onClick={() => void runMicCheck()} disabled={!granted || mic === 'checking'}>
          {mic === 'checking' ? t('speaking.gate.micChecking') : t('speaking.gate.testMic')}
        </Button>
        {mic === 'denied' && <p className="text-caption text-danger">{t('speaking.gate.micDenied')}</p>}
        {mic === 'failed' && <p className="text-caption text-danger">{t('speaking.gate.micFailed')}</p>}
        {preview && (
          <audio controls src={preview} className="w-full" aria-label={t('speaking.gate.micPreview')}>
            <track kind="captions" />
          </audio>
        )}
      </section>

      <Button onClick={onReady} disabled={!granted || mic !== 'ok'}>
        {t('speaking.gate.continue')}
      </Button>
      {skip && (mic === 'denied' || mic === 'failed') && (
        <Button variant="ghost" onClick={skip.onSkip}>
          {skip.label}
        </Button>
      )}
    </Card>
  );
}
