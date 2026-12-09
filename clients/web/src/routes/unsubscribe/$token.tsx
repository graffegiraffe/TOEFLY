import { useQuery } from '@tanstack/react-query';
import { createFileRoute, Link } from '@tanstack/react-router';
import { useTranslation } from 'react-i18next';
import { unsubscriptionQuery, useUnsubscribe } from '@/api/notifications';
import { Button, buttonClass } from '@/components/ui/button';
import { GlassPanel } from '@/components/ui/card';
import { Logo } from '@/components/ui/logo';
import { Mesh } from '@/components/ui/mesh';

export const Route = createFileRoute('/unsubscribe/$token')({
  component: UnsubscribePage,
});

/**
 * The link at the bottom of every non-transactional email (AC-19.07.4, INV-NTF-05): it works without signing in and
 * switches off only the emails of one type. Mail clients use the one-click POST of the List-Unsubscribe header.
 */
function UnsubscribePage() {
  const { t } = useTranslation();
  const { token } = Route.useParams();
  const info = useQuery(unsubscriptionQuery(token));
  const unsubscribe = useUnsubscribe(token);
  const type = info.data ? t(`notifications.types.${info.data.type}`) : '';
  return (
    <div className="relative grid min-h-dvh place-items-center bg-canvas px-4">
      <Mesh variant="auth" />
      <GlassPanel className="relative z-[1] flex w-full max-w-[440px] flex-col items-center gap-5 p-8 text-center">
        <Logo className="text-[28px]" />
        <h1 className="text-title-2 font-semibold text-ink">{t('unsubscribe.title')}</h1>
        {info.isError ? (
          <p role="alert" className="text-body text-danger">
            {t('unsubscribe.invalid')}
          </p>
        ) : info.isPending ? null : info.data.unsubscribed ? (
          <p role="status" className="text-body text-ink">
            {t('unsubscribe.done', { type })}
          </p>
        ) : (
          <>
            <p className="text-body text-ink">{t('unsubscribe.question', { type })}</p>
            <p className="text-caption text-ink-muted">{t('unsubscribe.hint')}</p>
            <Button block onClick={() => unsubscribe.mutate()} disabled={unsubscribe.isPending}>
              {t('unsubscribe.confirm')}
            </Button>
            {unsubscribe.isError && (
              <p role="alert" className="text-body text-danger">
                {t('errors.generic')}
              </p>
            )}
          </>
        )}
        <Link to="/settings/notifications" className={buttonClass('ghost')}>
          {t('unsubscribe.openSettings')}
        </Link>
      </GlassPanel>
    </div>
  );
}
