import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { render, screen } from '@testing-library/react';
import type { ReactNode } from 'react';
import { describe, expect, it } from 'vitest';
import { commentThreadsQuery } from '@/api/classroom';
import { AuthorRole, CommentTargetType, type CommentThread } from '@/api/generated/classroom';
import { CommentsPanel } from './comments-panel';
import { joinErrorKey } from '@/lib/classroom';

function withData(seed: (client: QueryClient) => void, node: ReactNode) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: Infinity } } });
  seed(client);
  return render(<QueryClientProvider client={client}>{node}</QueryClientProvider>);
}

const thread: CommentThread = {
  threadId: 'th-1',
  targetType: CommentTargetType.SubmissionVersion,
  targetId: 'sub-1',
  studentId: 'st-1',
  tutorId: 'tu-1',
  anchor: { start: 0, end: 13, quote: 'In my opinion' },
  resolved: false,
  createdAt: new Date('2026-12-09T10:00:00Z'),
  comments: [
    {
      commentId: 'c-1',
      authorId: 'tu-1',
      authorRole: AuthorRole.Tutor,
      authorName: 'Anna K.',
      body: '<script>alert(1)</script> Give an example here.',
      createdAt: new Date('2026-12-09T10:00:00Z'),
    },
  ],
};

describe('EP-25 comments panel', () => {
  it('T-F5-03: shows a comment as plain text, never as HTML, with the quoted passage', () => {
    const { container } = withData(
      (client) =>
        client.setQueryData(commentThreadsQuery(CommentTargetType.SubmissionVersion, 'sub-1', 'st-1').queryKey, [
          thread,
        ]),
      <CommentsPanel targetType={CommentTargetType.SubmissionVersion} targetId="sub-1" studentId="st-1" />,
    );
    expect(screen.getByText('<script>alert(1)</script> Give an example here.')).toBeInTheDocument();
    expect(container.querySelector('script')).toBeNull();
    expect(screen.getByText('In my opinion')).toBeInTheDocument();
    expect(screen.getByText('Anna K.')).toBeInTheDocument();
  });

  it('AC-25.01.1: the next thread shows the selected passage it will be attached to', () => {
    withData(
      (client) =>
        client.setQueryData(commentThreadsQuery(CommentTargetType.SubmissionVersion, 'sub-1', 'st-1').queryKey, []),
      <CommentsPanel
        targetType={CommentTargetType.SubmissionVersion}
        targetId="sub-1"
        studentId="st-1"
        anchor={{ start: 3, end: 7, quote: 'work' }}
        onClearAnchor={() => undefined}
      />,
    );
    expect(screen.getByTestId('comment-anchor')).toHaveTextContent('On: “work”');
    expect(screen.getByText('No comments yet.')).toBeInTheDocument();
  });

  it('AC-25.01.5: a learner without a tutor does not see the panel', () => {
    const { container } = withData(
      (client) => client.setQueryData(['classroom', 'enrollments'], []),
      <CommentsPanel targetType={CommentTargetType.SubmissionVersion} targetId="sub-1" />,
    );
    expect(container).toBeEmptyDOMElement();
  });
});

describe('US-22.03 join errors', () => {
  it('maps each refusal to its message', () => {
    expect(joinErrorKey('invitation-expired', 409)).toBe('classroom.join.expired');
    expect(joinErrorKey('seat-limit-reached', 409)).toBe('classroom.join.noSeats');
    expect(joinErrorKey('tutor-cannot-join', 403)).toBe('classroom.join.tutorAccount');
    expect(joinErrorKey('code-attempts-exceeded', 429)).toBe('classroom.join.tooManyAttempts');
    expect(joinErrorKey('dependency-unavailable', 503)).toBe('classroom.join.unavailable');
    expect(joinErrorKey('not-found', 404)).toBe('classroom.join.notFound');
    expect(joinErrorKey(undefined, 500)).toBe('errors.generic');
  });
});
