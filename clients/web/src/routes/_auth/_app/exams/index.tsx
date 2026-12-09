import { createFileRoute, notFound } from '@tanstack/react-router';
import { ExamList } from '@/components/exam/exam-list';

/** Mock exams (docs/07-ux-ui.md §5.12): the session in progress, past results and the start of a new exam. */
export const Route = createFileRoute('/_auth/_app/exams/')({
  beforeLoad: ({ context }) => {
    if (!context.session.user.roles.includes('STUDENT')) {
      throw notFound();
    }
  },
  component: ExamList,
});
