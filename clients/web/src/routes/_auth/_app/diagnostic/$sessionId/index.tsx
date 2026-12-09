import { createFileRoute, notFound } from '@tanstack/react-router';
import { ExamRunner } from '@/components/exam/exam-runner';

/** Diagnostic runner (docs/07-ux-ui.md §5.4), full screen over the app shell. */
export const Route = createFileRoute('/_auth/_app/diagnostic/$sessionId/')({
  beforeLoad: ({ context }) => {
    if (!context.session.user.roles.includes('STUDENT')) {
      throw notFound();
    }
  },
  component: DiagnosticRunnerPage,
});

function DiagnosticRunnerPage() {
  const { sessionId } = Route.useParams();
  return <ExamRunner sessionId={sessionId} />;
}
