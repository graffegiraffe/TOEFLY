import { createFileRoute, notFound } from '@tanstack/react-router';
import { ExamResultView } from '@/components/exam/exam-result';

/** Mock exam result (docs/07-ux-ui.md §5.12): overall band, CEFR, comparable 0–120 and the sections. */
export const Route = createFileRoute('/_auth/_app/exams/$sessionId/result')({
  beforeLoad: ({ context }) => {
    if (!context.session.user.roles.includes('STUDENT')) {
      throw notFound();
    }
  },
  component: MockExamResultPage,
});

function MockExamResultPage() {
  const { sessionId } = Route.useParams();
  return <ExamResultView sessionId={sessionId} />;
}
