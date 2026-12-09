import { createFileRoute, notFound } from '@tanstack/react-router';
import { ExamIntro } from '@/components/exam/exam-intro';

/** Diagnostic intro (docs/07-ux-ui.md §5.4): sections, rules and the start of the session. */
export const Route = createFileRoute('/_auth/_app/diagnostic/')({
  beforeLoad: ({ context }) => {
    if (!context.session.user.roles.includes('STUDENT')) {
      throw notFound();
    }
  },
  component: DiagnosticIntroPage,
});

function DiagnosticIntroPage() {
  return <ExamIntro kind="DIAGNOSTIC" />;
}
