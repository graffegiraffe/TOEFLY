import { createFileRoute, notFound } from '@tanstack/react-router';
import { z } from 'zod';
import { ExamIntro } from '@/components/exam/exam-intro';

const search = z.object({ weekTaskId: z.string().optional() });

/** Mock exam intro (docs/07-ux-ui.md §5.12); `weekTaskId` is the MOCK_EXAM task of the week the exam closes. */
export const Route = createFileRoute('/_auth/_app/exams/start')({
  validateSearch: search,
  beforeLoad: ({ context }) => {
    if (!context.session.user.roles.includes('STUDENT')) {
      throw notFound();
    }
  },
  component: MockExamIntroPage,
});

function MockExamIntroPage() {
  const { weekTaskId } = Route.useSearch();
  return <ExamIntro kind="MOCK_EXAM" weekTaskId={weekTaskId} />;
}
