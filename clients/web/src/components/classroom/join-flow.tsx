import { useQuery } from '@tanstack/react-query';
import { Check, X } from 'lucide-react';
import { useState, type FormEvent } from 'react';
import { useTranslation } from 'react-i18next';
import { invitationPreviewQuery, myEnrollmentsQuery, useAcceptInvitation } from '@/api/classroom';
import type { Enrollment } from '@/api/generated/classroom';
import { inputClass, labelClass } from '@/components/settings/settings-ui';
import { Button } from '@/components/ui/button';
import { Card } from '@/components/ui/card';
import { ConfirmDialog } from '@/components/writing/confirm-dialog';
import { normalizeInviteCode, problemFrom } from '@/lib/classroom';

/** The message of a refused join (AC-22.03.4, AC-22.03.7, AC-22.04.1, AC-22.02.4). */
export function joinErrorKey(slug: string | undefined, status: number | undefined): string {
  switch (slug) {
    case 'invitation-expired':
      return 'classroom.join.expired';
    case 'seat-limit-reached':
      return 'classroom.join.noSeats';
    case 'tutor-cannot-join':
      return 'classroom.join.tutorAccount';
    case 'code-attempts-exceeded':
      return 'classroom.join.tooManyAttempts';
    case 'dependency-unavailable':
      return 'classroom.join.unavailable';
    default:
      return status === 404 ? 'classroom.join.notFound' : 'errors.generic';
  }
}

interface JoinFlowProps {
  /** A code or link token that came with the page (`/join/$token`). */
  initialCode?: string;
  onJoined?: (enrollment: Enrollment) => void;
}

/**
 * "Enter invite code" → tutor card and consent → "Join" (US-22.03). A learner with another tutor confirms the
 * switch first (AC-22.03.3).
 */
export function JoinFlow({ initialCode, onJoined }: JoinFlowProps) {
  const { t } = useTranslation();
  const [input, setInput] = useState(initialCode ?? '');
  const [code, setCode] = useState<string | null>(initialCode ? normalizeInviteCode(initialCode) : null);
  const [invalid, setInvalid] = useState(false);
  const submit = (event: FormEvent) => {
    event.preventDefault();
    const normalized = normalizeInviteCode(input);
    setInvalid(!normalized);
    setCode(normalized);
  };
  return (
    <div className="flex flex-col gap-4">
      <form onSubmit={submit} className="flex flex-wrap items-end gap-3">
        <label className={labelClass}>
          {t('classroom.join.codeLabel')}
          <input
            className={`${inputClass} w-56 font-mono uppercase tracking-wider`}
            value={input}
            placeholder="K7F2-9QXA"
            autoComplete="off"
            onChange={(event) => setInput(event.target.value)}
          />
        </label>
        <Button type="submit" variant="secondary" disabled={!input.trim()}>
          {t('classroom.join.check')}
        </Button>
      </form>
      {invalid && (
        <p role="alert" className="text-body text-danger">
          {t('classroom.join.badCode')}
        </p>
      )}
      {code && <Consent key={code} code={code} onJoined={onJoined} />}
    </div>
  );
}

function Consent({ code, onJoined }: { code: string; onJoined?: (enrollment: Enrollment) => void }) {
  const { t } = useTranslation();
  const preview = useQuery(invitationPreviewQuery(code));
  const enrollments = useQuery(myEnrollmentsQuery);
  const accept = useAcceptInvitation();
  const [confirming, setConfirming] = useState(false);
  const current = enrollments.data?.find((enrollment) => enrollment.status === 'ACTIVE');

  if (preview.isPending) {
    return <div className="h-40 animate-pulse rounded-xl bg-surface-sunken" aria-busy="true" />;
  }
  const previewProblem = problemFrom(preview.error);
  if (preview.isError || !preview.data.valid) {
    return (
      <p role="alert" className="text-body text-danger">
        {t(preview.data && !preview.data.valid ? 'classroom.join.expired' : joinErrorKey(previewProblem?.slug, previewProblem?.status))}
      </p>
    );
  }
  const data = preview.data;
  const join = (replaceCurrentTutor: boolean) =>
    accept.mutate(
      { code, replaceCurrentTutor },
      {
        onSuccess: (enrollment) => onJoined?.(enrollment),
        onError: (error) => {
          if (problemFrom(error)?.slug === 'already-enrolled') setConfirming(true);
        },
      },
    );
  const problem = problemFrom(accept.error);
  return (
    <Card className="flex flex-col gap-4" data-testid="invitation-consent">
      <div>
        <h2 className="text-title-3 font-semibold text-ink">{t('classroom.join.invitedBy', { name: data.tutorName })}</h2>
        {data.tutorBio && <p className="mt-1 whitespace-pre-wrap text-body text-ink-muted">{data.tutorBio}</p>}
      </div>
      <div className="grid gap-4 sm:grid-cols-2">
        <section>
          <h3 className="text-caption font-semibold uppercase tracking-wide text-ink-muted">
            {t('classroom.join.sees')}
          </h3>
          <ul className="mt-2 flex flex-col gap-1">
            {data.scopes.map((scope) => (
              <li key={scope} className="flex items-center gap-2 text-body text-ink">
                <Check className="size-4 text-success" aria-hidden="true" />
                {t(`classroom.scope.${scope}`)}
              </li>
            ))}
          </ul>
        </section>
        <section>
          <h3 className="text-caption font-semibold uppercase tracking-wide text-ink-muted">
            {t('classroom.join.doesNotSee')}
          </h3>
          <ul className="mt-2 flex flex-col gap-1">
            {data.hiddenFromTutor.map((hidden) => (
              <li key={hidden} className="flex items-center gap-2 text-body text-ink">
                <X className="size-4 text-ink-muted" aria-hidden="true" />
                {t(`classroom.hidden.${hidden}`)}
              </li>
            ))}
          </ul>
        </section>
      </div>
      <div className="flex items-center gap-3">
        <Button onClick={() => join(false)} disabled={accept.isPending}>
          {t('classroom.join.join')}
        </Button>
      </div>
      {accept.isSuccess && (
        <p role="status" className="text-body text-success">
          {t('classroom.join.joined', { name: data.tutorName })}
        </p>
      )}
      {problem && problem.slug !== 'already-enrolled' && (
        <p role="alert" className="text-body text-danger">
          {t(joinErrorKey(problem.slug, problem.status))}
        </p>
      )}
      <ConfirmDialog
        open={confirming}
        title={t('classroom.join.oneTutorTitle')}
        text={t('classroom.join.oneTutor', { current: current?.tutorName ?? '', name: data.tutorName })}
        confirm={t('classroom.join.switch')}
        cancel={t('classroom.cancel')}
        onCancel={() => setConfirming(false)}
        onConfirm={() => {
          setConfirming(false);
          join(true);
        }}
      />
    </Card>
  );
}
