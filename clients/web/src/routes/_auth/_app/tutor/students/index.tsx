import { createFileRoute, notFound } from '@tanstack/react-router';
import { Dashboard } from '@/components/classroom/dashboard';
import { WorkspaceGate } from '@/components/classroom/workspace-gate';
import { isTutor } from '@/lib/classroom';

export const Route = createFileRoute('/_auth/_app/tutor/students/')({
  beforeLoad: ({ context }) => {
    if (!isTutor(context.session.user.roles)) {
      throw notFound();
    }
  },
  component: () => <WorkspaceGate>{() => <Dashboard />}</WorkspaceGate>,
});
