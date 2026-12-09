import { useQuery } from '@tanstack/react-query';
import { createFileRoute, notFound } from '@tanstack/react-router';
import { Copy } from 'lucide-react';
import { useState, type FormEvent } from 'react';
import { useTranslation } from 'react-i18next';
import { invitationsQuery, useCreateInvitation, useRevokeInvitation } from '@/api/classroom';
import { InvitationStatus, type Invitation } from '@/api/generated/classroom';
import { WorkspaceGate } from '@/components/classroom/workspace-gate';
import { inputClass, labelClass } from '@/components/settings/settings-ui';
import { Button } from '@/components/ui/button';
import { Card } from '@/components/ui/card';
import { cn } from '@/lib/cn';
import { formatInviteCode, isTutor, problemFrom } from '@/lib/classroom';

export const Route = createFileRoute('/_auth/_app/tutor/invitations')({
  beforeLoad: ({ context }) => {
    if (!isTutor(context.session.user.roles)) {
      throw notFound();
    }
  },
  component: () => <WorkspaceGate>{(profile) => <Invitations seats={profile.workspace} />}</WorkspaceGate>,
});

/** The link of the web client: the API gives one, but the learner opens it in the app they are using. */
function joinUrl(invitation: Invitation): string {
  return `${window.location.origin}/join/${invitation.token}`;
}

const STATUS_TONE: Record<string, string> = {
  PENDING: 'bg-accent-soft text-accent-on-soft',
  ACCEPTED: 'bg-success-soft text-success',
  EXPIRED: 'bg-surface-sunken text-ink-muted',
  REVOKED: 'bg-danger-soft text-danger',
};

/** Invitations (docs/07 §5.26, US-22.02): link and 8-character code; the platform does not send them itself. */
function Invitations({ seats }: { seats: { seatLimit: number; seatsUsed: number } }) {
  const { t, i18n } = useTranslation();
  const invitations = useQuery(invitationsQuery);
  const create = useCreateInvitation();
  const revoke = useRevokeInvitation();
  const [maxUses, setMaxUses] = useState('');
  const date = new Intl.DateTimeFormat(i18n.language, { dateStyle: 'medium' });
  const submit = (event: FormEvent) => {
    event.preventDefault();
    const uses = Number.parseInt(maxUses, 10);
    create.mutate(Number.isFinite(uses) && uses > 0 ? { maxUses: uses } : {});
  };
  const problem = problemFrom(create.error);
  return (
    <div className="flex flex-col gap-6">
      <header>
        <h1 className="text-title-1 font-semibold tracking-tight text-ink">{t('classroom.invitations.title')}</h1>
        <p className="text-body text-ink-muted">
          {t('classroom.invitations.seats', { used: seats.seatsUsed, limit: seats.seatLimit })}
        </p>
      </header>
      <Card className="flex flex-col gap-4">
        <form onSubmit={submit} className="flex flex-wrap items-end gap-3">
          <label className={labelClass}>
            {t('classroom.invitations.maxUses')}
            <input
              type="number"
              min={1}
              max={30}
              className={`${inputClass} w-32`}
              value={maxUses}
              placeholder={String(Math.max(1, seats.seatLimit - seats.seatsUsed))}
              onChange={(event) => setMaxUses(event.target.value)}
            />
          </label>
          <Button type="submit" disabled={create.isPending}>
            {t('classroom.invitations.create')}
          </Button>
        </form>
        {problem && (
          <p role="alert" className="text-body text-danger">
            {t(problem.slug === 'seat-limit-reached' ? 'classroom.invitations.noSeats' : 'errors.generic')}
          </p>
        )}
        {create.data && <NewInvitation invitation={create.data} />}
      </Card>
      <Card className="p-0">
        {invitations.isPending && <div className="h-24 animate-pulse bg-surface-sunken" aria-busy="true" />}
        {invitations.data?.length === 0 && (
          <p className="p-4 text-body text-ink-muted">{t('classroom.invitations.none')}</p>
        )}
        <ul>
          {invitations.data?.map((invitation) => (
            <li
              key={invitation.invitationId}
              className="flex flex-wrap items-center gap-3 border-b border-border px-4 py-3 last:border-b-0"
            >
              <span className="font-mono text-body font-semibold tracking-wider text-ink">
                {formatInviteCode(invitation.code)}
              </span>
              <span
                className={cn(
                  'rounded-full px-2 py-0.5 text-[11px] font-semibold',
                  STATUS_TONE[invitation.status] ?? STATUS_TONE.EXPIRED,
                )}
              >
                {t(`classroom.invitationStatus.${invitation.status}`)}
              </span>
              <span className="min-w-0 flex-1 text-caption text-ink-muted">
                {t('classroom.invitations.uses', { used: invitation.usesCount, max: invitation.maxUses })} ·{' '}
                {t('classroom.invitations.expires', { date: date.format(invitation.expiresAt) })}
              </span>
              {invitation.status === InvitationStatus.Pending && (
                <>
                  <CopyButton text={joinUrl(invitation)} label={t('classroom.invitations.copyLink')} />
                  <Button
                    variant="ghost"
                    onClick={() => revoke.mutate(invitation.invitationId)}
                    disabled={revoke.isPending}
                  >
                    {t('classroom.invitations.revoke')}
                  </Button>
                </>
              )}
            </li>
          ))}
        </ul>
      </Card>
    </div>
  );
}

function NewInvitation({ invitation }: { invitation: Invitation }) {
  const { t } = useTranslation();
  return (
    <div className="flex flex-col gap-3 rounded-lg bg-surface-sunken p-4" data-testid="new-invitation">
      <div className="flex flex-wrap items-center gap-3">
        <span className="text-caption font-semibold text-ink-muted">{t('classroom.invitations.code')}</span>
        <span className="font-mono text-title-3 font-semibold tracking-widest text-ink">
          {formatInviteCode(invitation.code)}
        </span>
        <CopyButton text={invitation.code} label={t('classroom.invitations.copyCode')} />
      </div>
      <div className="flex flex-wrap items-center gap-3">
        <span className="text-caption font-semibold text-ink-muted">{t('classroom.invitations.link')}</span>
        <span className="min-w-0 break-all font-mono text-caption text-ink">{joinUrl(invitation)}</span>
        <CopyButton text={joinUrl(invitation)} label={t('classroom.invitations.copyLink')} />
      </div>
    </div>
  );
}

function CopyButton({ text, label }: { text: string; label: string }) {
  const { t } = useTranslation();
  const [copied, setCopied] = useState(false);
  const copy = async () => {
    try {
      await navigator.clipboard.writeText(text);
      setCopied(true);
      window.setTimeout(() => setCopied(false), 2000);
    } catch {
      setCopied(false);
    }
  };
  return (
    <Button variant="secondary" className="h-9 px-3" onClick={() => void copy()}>
      <Copy className="size-4" aria-hidden="true" />
      {copied ? t('classroom.invitations.copied') : label}
    </Button>
  );
}
