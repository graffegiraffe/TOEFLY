import type { PendingApproval, Week, WeekSummary, WeekTask } from '@/api/generated/planning';

/**
 * Pure logic of the tutor workspace and of "My tutor" (docs/02 EP-22, EP-23, EP-25, EP-26): invite codes, the
 * countdown to auto-publishing, the dashboard rows and the week editor columns.
 */

/** Alphabet of invite codes without the ambiguous 0/O/1/I (AC-22.02.1). */
const CODE = /^[A-HJ-NP-Z2-9]{8}$/;
/** 32 random bytes, url-safe Base64 without padding: the token of `/join/<token>`. */
const TOKEN = /^[A-Za-z0-9_-]{43}$/;

/** What the learner typed, as the API expects it: a code without spaces or the dash, or a link token; else null. */
export function normalizeInviteCode(input: string): string | null {
  const trimmed = input.trim();
  const fromLink = /\/join\/([A-Za-z0-9_-]{43})(?:[/?#]|$)/.exec(trimmed);
  if (fromLink) {
    return fromLink[1]!;
  }
  if (TOKEN.test(trimmed)) {
    return trimmed;
  }
  const code = trimmed.replace(/[\s-]/g, '').toUpperCase();
  return CODE.test(code) ? code : null;
}

/** "K7F29QXA" → "K7F2-9QXA" (docs/07 §5.26). */
export function formatInviteCode(code: string): string {
  return code.length === 8 ? `${code.slice(0, 4)}-${code.slice(4)}` : code;
}

/** Hours may pass 24: "Auto-publishes in 31:12:40" (docs/07 §5.23). */
export function formatCountdown(ms: number): string {
  const total = Math.max(0, Math.floor(ms / 1000));
  const hours = Math.floor(total / 3600);
  const minutes = Math.floor((total % 3600) / 60);
  const seconds = total % 60;
  return [hours, minutes, seconds].map((part) => String(part).padStart(2, '0')).join(':');
}

const WARNING_MS = 6 * 3600 * 1000;

/** The timer turns to warning under 6 hours (docs/07 §5.23). */
export function countdownTone(ms: number): 'normal' | 'warning' {
  return ms < WARNING_MS ? 'warning' : 'normal';
}

export function isTutor(roles: readonly string[]): boolean {
  return roles.includes('TUTOR');
}

export function isStudent(roles: readonly string[]): boolean {
  return roles.includes('STUDENT');
}

/** The week a tutor talks about: the running one, else the last published, else the first. */
export function currentWeekOf(weeks: readonly WeekSummary[]): WeekSummary | undefined {
  const sorted = [...weeks].sort((a, b) => a.weekNo - b.weekNo);
  return (
    sorted.find((week) => week.status === 'IN_PROGRESS') ??
    [...sorted].reverse().find((week) => week.status === 'PUBLISHED') ??
    [...sorted].reverse().find((week) => week.status === 'COMPLETED') ??
    sorted[0]
  );
}

export interface DashboardRow {
  studentId: string;
  displayName: string;
  email?: string | null;
  current?: WeekSummary;
  draft?: PendingApproval;
}

export type DashboardFilter = 'ALL' | 'AWAITING';

export function dashboardRows(
  students: readonly { studentId: string; displayName: string; email?: string | null }[],
  weeksByStudent: ReadonlyMap<string, readonly WeekSummary[]>,
  pending: readonly PendingApproval[],
): DashboardRow[] {
  return students.map((student) => ({
    studentId: student.studentId,
    displayName: student.displayName,
    email: student.email,
    current: currentWeekOf(weeksByStudent.get(student.studentId) ?? []),
    draft: pending
      .filter((draft) => draft.studentId === student.studentId)
      .sort((a, b) => a.approvalDeadline.getTime() - b.approvalDeadline.getTime())[0],
  }));
}

export function filterRows(rows: readonly DashboardRow[], filter: DashboardFilter): DashboardRow[] {
  return filter === 'AWAITING' ? rows.filter((row) => row.draft) : [...rows];
}

/** All tasks of the week in the columns of "By day", each column ordered by `ordinal`. */
export function tasksByDay(week: Week): Map<number, WeekTask[]> {
  const days = new Map<number, WeekTask[]>();
  for (let day = 1; day <= week.dayCount; day += 1) {
    days.set(day, []);
  }
  for (const block of week.sections) {
    for (const task of block.tasks) {
      const list = days.get(task.dayIndex) ?? [];
      list.push(task);
      days.set(task.dayIndex, list);
    }
  }
  for (const list of days.values()) {
    list.sort((a, b) => a.ordinal - b.ordinal);
  }
  return days;
}

/**
 * The passage of `text` the reader selected, as an anchor of a comment thread (AC-25.01.1): the first occurrence of
 * the selection, where any run of whitespace matches any other (a selection across lines differs from the text in
 * its line breaks); the quote is cut to 500 characters. Null for an empty selection or one outside the text.
 */
export function anchorOf(text: string, selection: string): { start: number; end: number; quote: string } | null {
  const words = selection.trim().split(/\s+/).filter(Boolean);
  if (words.length === 0) return null;
  const pattern = new RegExp(words.map((word) => word.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')).join('\\s+'));
  const match = pattern.exec(text);
  if (!match) return null;
  return { start: match.index, end: match.index + match[0].length, quote: match[0].slice(0, 500) };
}

/** Statuses the tutor may still change (AC-23.01.1, AC-23.01.5). */
export function editable(week: Pick<Week, 'status'>): boolean {
  return week.status === 'AWAITING_TUTOR_APPROVAL' || week.status === 'PUBLISHED' || week.status === 'IN_PROGRESS';
}

/** A started task cannot be removed (AC-23.01.2). */
export function removable(task: Pick<WeekTask, 'status'>): boolean {
  return task.status === 'PENDING';
}

/** A problem answer reduced to what the screens branch on. */
export interface Problem {
  status: number;
  slug: string;
  detail?: string;
}

/** Reads the RFC 9457 body of a generated-client error; any other failure becomes status 0. */
export async function problemOf(error: unknown): Promise<Problem> {
  const response = (error as { response?: Response } | null)?.response;
  if (!response || typeof response.status !== 'number') {
    return { status: 0, slug: 'network' };
  }
  try {
    const body = (await response.clone().json()) as { type?: string; detail?: string };
    const slug = body.type ? (body.type.split('/').pop() ?? '') : '';
    return { status: response.status, slug, detail: body.detail };
  } catch {
    return { status: response.status, slug: '' };
  }
}

/** A thrown {@link Problem}, so mutations can be told apart in `onError`. */
export class ProblemError extends Error {
  constructor(readonly problem: Problem) {
    super(`${problem.status} ${problem.slug}`);
  }
}

/** Runs a call and turns its error into a {@link ProblemError}. */
export async function withProblem<T>(call: () => Promise<T>): Promise<T> {
  try {
    return await call();
  } catch (error) {
    throw new ProblemError(await problemOf(error));
  }
}

export function problemFrom(error: unknown): Problem | undefined {
  return error instanceof ProblemError ? error.problem : undefined;
}

/** The message of a refused join (AC-22.03.4, AC-22.03.7, AC-22.04.1, AC-22.02.4). */
export function joinErrorKey(slug: string | undefined, status: number | undefined): string {
  switch (slug) {
    case 'invitation-expired':
      return 'classroom.join.expired';
    case 'seat-limit-reached':
      return 'classroom.join.noSeats';
    case 'tutor-cannot-join':
      return 'classroom.join.tutorAccount';
    case 'code-attempts-exceeded':
      return 'classroom.join.tooManyAttempts';
    case 'dependency-unavailable':
      return 'classroom.join.unavailable';
    default:
      return status === 404 ? 'classroom.join.notFound' : 'errors.generic';
  }
}
