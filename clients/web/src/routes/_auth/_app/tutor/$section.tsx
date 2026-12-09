import { createFileRoute, notFound } from '@tanstack/react-router';
import { useTranslation } from 'react-i18next';
import { EmptyState } from '@/components/ui/empty-state';

// Students, week drafts and invitations have their own routes; tasks and materials come after the show (docs/12 §3.1).
const SECTIONS = ['tasks', 'materials'];

/** Sections of the tutor workspace without a screen yet (AC-05.03.3). */
export const Route = createFileRoute('/_auth/_app/tutor/$section')({
  beforeLoad: ({ params, context }) => {
    if (!SECTIONS.includes(params.section) || !context.session.user.roles.includes('TUTOR')) {
      throw notFound();
    }
  },
  component: Placeholder,
});

function Placeholder() {
  const { t } = useTranslation();
  return <EmptyState title={t('classroom.later.title')} text={t('classroom.later.text')} />;
}
