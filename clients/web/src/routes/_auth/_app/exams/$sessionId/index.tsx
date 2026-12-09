import { createFileRoute, notFound } from '@tanstack/react-router';
import { ExamRunner } from '@/components/exam/exam-runner';

/** Mock exam runner (docs/07-ux-ui.md §5.12), full screen over the app shell. */
export const Route = createFileRoute('/_auth/_app/exams/$sessionId/')({
  beforeLoad: ({ context }) => {
    if (!context.session.user.roles.includes('STUDENT')) {
      throw notFound();
    }
  },
  component: MockExamRunnerPage,
});

function MockExamRunnerPage() {
  const { sessionId } = Route.useParams();
  return <ExamRunner sessionId={sessionId} />;
}
