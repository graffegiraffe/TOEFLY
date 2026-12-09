import { createFileRoute, Link } from '@tanstack/react-router';
import { useTranslation } from 'react-i18next';
import { JoinFlow } from '@/components/classroom/join-flow';
import { buttonClass } from '@/components/ui/button';
import { isStudent, isTutor } from '@/lib/classroom';

/** The invitation link `/join/<token>` opens the consent screen (AC-22.02.1, AC-22.03.1). */
export const Route = createFileRoute('/_auth/_app/join/$token')({
  component: JoinPage,
});

function JoinPage() {
  const { t } = useTranslation();
  const { token } = Route.useParams();
  const { session } = Route.useRouteContext();
  if (!isStudent(session.user.roles) || isTutor(session.user.roles)) {
    // AC-22.03.7: a tutor account cannot join as a student (every account also has STUDENT).
    return (
      <p role="alert" className="text-body text-danger">
        {t('classroom.join.tutorAccount')}
      </p>
    );
  }
  return (
    <div className="flex max-w-[720px] flex-col gap-6">
      <h1 className="text-title-1 font-semibold tracking-tight text-ink">{t('classroom.join.title')}</h1>
      <JoinFlow initialCode={token} />
      <Link to="/settings/tutor" className={buttonClass('ghost')}>
        {t('classroom.myTutor.open')}
      </Link>
    </div>
  );
}
