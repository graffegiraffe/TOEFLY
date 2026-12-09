import { createFileRoute, notFound } from '@tanstack/react-router';
import { ExamResultView } from '@/components/exam/exam-result';

/** Diagnostic result (docs/07-ux-ui.md §5.4): bands by section, CEFR and the way to the plan. */
export const Route = createFileRoute('/_auth/_app/diagnostic/$sessionId/result')({
  beforeLoad: ({ context }) => {
    if (!context.session.user.roles.includes('STUDENT')) {
      throw notFound();
    }
  },
  component: DiagnosticResultPage,
});

function DiagnosticResultPage() {
  const { sessionId } = Route.useParams();
  return <ExamResultView sessionId={sessionId} />;
}
