import { queryOptions, useMutation, useQueryClient } from '@tanstack/react-query';
import type {
  CommentTargetType,
  CreateCommentThreadRequest,
  CreateInvitationRequest,
  InvitationPreview,
} from './generated/classroom';
import type { AddWeekTaskRequest, WeekSection, WeekTaskPatch } from './generated/planning';
import { api } from './client';
import { newKey, versionOf } from './practice';
import { withProblem } from '@/lib/classroom';

/**
 * Tutor workspace (docs/05 §6.11 classroom-service and the tutor operations of planning-service §6.7): profile,
 * invitations, enrollments, students, comment threads, a student's weeks and the week editor.
 */

export const tutorProfileQuery = queryOptions({
  queryKey: ['classroom', 'tutor-profile'],
  queryFn: () => api.tutorProfile.getTutorProfile(),
});

export const studentsQuery = queryOptions({
  queryKey: ['classroom', 'students'],
  queryFn: () => withProblem(() => api.students.listStudents()),
  retry: false,
});

export const studentQuery = (studentId: string) =>
  queryOptions({
    queryKey: ['classroom', 'student', studentId],
    queryFn: () => withProblem(() => api.students.getStudent({ studentId })),
    retry: false,
  });

export const invitationsQuery = queryOptions({
  queryKey: ['classroom', 'invitations'],
  queryFn: async () => (await api.invitations.listInvitations({})).items,
});

export const myEnrollmentsQuery = queryOptions({
  queryKey: ['classroom', 'enrollments'],
  queryFn: async () => (await api.enrollments.listMyEnrollments()).items,
});

export const invitationPreviewQuery = (code: string) =>
  queryOptions({
    queryKey: ['classroom', 'invitation-preview', code],
    queryFn: (): Promise<InvitationPreview> => withProblem(() => api.invitations.previewInvitation({ code })),
    retry: false,
  });

export const commentThreadsQuery = (targetType: CommentTargetType, targetId: string, studentId?: string) =>
  queryOptions({
    queryKey: ['classroom', 'comment-threads', targetType, targetId, studentId ?? 'me'],
    queryFn: async () => (await api.commentThreads.listCommentThreads({ targetType, targetId, studentId })).items,
  });

// ---- planning-service, tutor side ----

export const pendingApprovalsQuery = queryOptions({
  queryKey: ['planning', 'tutor', 'pending-approvals'],
  queryFn: async () => (await api.planningTutor.listPendingApprovals({ limit: 100 })).items,
  retry: false,
});

export const studentWeeksQuery = (studentId: string) =>
  queryOptions({
    queryKey: ['planning', 'tutor', 'student-weeks', studentId],
    queryFn: async () => (await withProblem(() => api.planningTutor.listStudentWeeks({ studentId }))).items,
    retry: false,
  });

export const studentSubmissionsQuery = (studentId: string) =>
  queryOptions({
    queryKey: ['assessment', 'tutor', 'submissions', studentId],
    queryFn: async () => (await api.submissions.listSubmissions({ studentId, limit: 50 })).items,
    retry: false,
  });

export const tutorWeekQuery = (weekId: string) =>
  queryOptions({
    queryKey: ['planning', 'tutor', 'week', weekId],
    queryFn: async () => {
      const response = await withProblem(() => api.weeks.getWeekRaw({ weekId }));
      const week = await response.value();
      return { ...week, version: versionOf(response.raw.headers.get('ETag'), week.version) };
    },
    retry: false,
  });

function useInvalidate(...prefixes: string[][]) {
  const client = useQueryClient();
  return () => Promise.all(prefixes.map((queryKey) => client.invalidateQueries({ queryKey })));
}

export function useCreateInvitation() {
  const invalidate = useInvalidate(['classroom', 'invitations']);
  return useMutation({
    mutationFn: (request: CreateInvitationRequest) =>
      withProblem(() =>
        api.invitations.createInvitation({ idempotencyKey: newKey(), createInvitationRequest: request }),
      ),
    onSuccess: invalidate,
  });
}

export function useRevokeInvitation() {
  const invalidate = useInvalidate(['classroom', 'invitations']);
  return useMutation({
    mutationFn: (invitationId: string) => withProblem(() => api.invitations.revokeInvitation({ invitationId })),
    onSuccess: invalidate,
  });
}

export function useAcceptInvitation() {
  const invalidate = useInvalidate(['classroom'], ['planning'], ['billing']);
  return useMutation({
    mutationFn: ({ code, replaceCurrentTutor }: { code: string; replaceCurrentTutor: boolean }) =>
      withProblem(() =>
        api.invitations.acceptInvitation({
          code,
          idempotencyKey: newKey(),
          acceptInvitationRequest: { replaceCurrentTutor },
        }),
      ),
    onSuccess: invalidate,
  });
}

/** Leave the tutor (learner) or remove the student (tutor); access ends at once (AC-22.07.1, AC-26.02.1). */
export function useEndEnrollment() {
  const invalidate = useInvalidate(['classroom'], ['planning']);
  return useMutation({
    mutationFn: (enrollmentId: string) => withProblem(() => api.enrollments.endEnrollment({ enrollmentId })),
    onSuccess: invalidate,
  });
}

export function useCreateThread() {
  const invalidate = useInvalidate(['classroom', 'comment-threads']);
  return useMutation({
    mutationFn: (request: CreateCommentThreadRequest) =>
      withProblem(() =>
        api.commentThreads.createCommentThread({ idempotencyKey: newKey(), createCommentThreadRequest: request }),
      ),
    onSuccess: invalidate,
  });
}

export function useReply() {
  const invalidate = useInvalidate(['classroom', 'comment-threads']);
  return useMutation({
    mutationFn: ({ threadId, body }: { threadId: string; body: string }) =>
      withProblem(() =>
        api.commentThreads.addComment({ threadId, idempotencyKey: newKey(), createCommentRequest: { body } }),
      ),
    onSuccess: invalidate,
  });
}

export function useResolveThread() {
  const invalidate = useInvalidate(['classroom', 'comment-threads']);
  return useMutation({
    mutationFn: ({ threadId, resolved }: { threadId: string; resolved: boolean }) =>
      withProblem(() => api.commentThreads.patchCommentThread({ threadId, commentThreadPatch: { resolved } })),
    onSuccess: invalidate,
  });
}

/**
 * A task the tutor adds (AC-23.01.1). The generated `AddWeekTaskRequest` intersects each `kind` literal with a
 * string enum, which TypeScript reduces to `never`, so the editor builds this shape and the client sends it as is.
 */
export type NewWeekTask =
  | { kind: 'ITEM_SET'; itemSetId: string; weekSection: WeekSection; dayIndex: number; note?: string }
  | {
      kind: 'EXTERNAL_RESOURCE';
      resourceUrl: string;
      title: string;
      estimatedMinutes?: number;
      weekSection: WeekSection;
      dayIndex: number;
      note?: string;
    };

/** Week editor commands; each sends the week version as If-Match (docs/05 §2.7). */
export function useWeekEditor(weekId: string, version: number) {
  const invalidate = useInvalidate(['planning', 'tutor']);
  const ifMatch = `"${version}"`;
  const add = useMutation({
    mutationFn: (request: NewWeekTask) =>
      withProblem(() =>
        api.weeks.addWeekTask({
          weekId,
          ifMatch,
          idempotencyKey: newKey(),
          addWeekTaskRequest: request as unknown as AddWeekTaskRequest,
        }),
      ),
    onSettled: invalidate,
  });
  const remove = useMutation({
    mutationFn: (taskId: string) => withProblem(() => api.weeks.deleteWeekTask({ weekId, taskId, ifMatch })),
    onSettled: invalidate,
  });
  const patch = useMutation({
    mutationFn: ({ taskId, change }: { taskId: string; change: WeekTaskPatch }) =>
      withProblem(() => api.weeks.patchWeekTask({ weekId, taskId, ifMatch, weekTaskPatch: change })),
    onSettled: invalidate,
  });
  const approve = useMutation({
    mutationFn: (note?: string) =>
      withProblem(() =>
        api.weeks.approveWeek({
          weekId,
          idempotencyKey: newKey(),
          approveWeekRequest: note ? { note } : {},
        }),
      ),
    onSettled: invalidate,
  });
  return { add, remove, patch, approve };
}
