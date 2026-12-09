import { describe, expect, it } from 'vitest';
import { ResponseError } from '@/api/generated';
import {
  WeekStatus,
  WeekTaskStatus,
  type PendingApproval,
  type Week,
  type WeekSummary,
} from '@/api/generated/planning';
import {
  anchorOf,
  countdownTone,
  currentWeekOf,
  dashboardRows,
  editable,
  filterRows,
  formatCountdown,
  formatInviteCode,
  normalizeInviteCode,
  problemFrom,
  removable,
  tasksByDay,
  withProblem,
} from './classroom';

const TOKEN = 'abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQ';

function summary(weekNo: number, status: WeekSummary['status'], progress = 0): WeekSummary {
  return {
    weekId: `w${weekNo}`,
    weekNo,
    status,
    startDate: new Date('2026-12-01'),
    endDate: new Date('2026-12-07'),
    mockExam: false,
    progressPercent: progress,
  };
}

describe('AC-22.02.1 invite codes', () => {
  it('normalizes a typed code: case, spaces and the dash do not matter', () => {
    expect(normalizeInviteCode(' k7f2-9qxa ')).toBe('K7F29QXA');
    expect(normalizeInviteCode('K7F2 9QXA')).toBe('K7F29QXA');
  });

  it('takes the token of a pasted link or a bare token', () => {
    expect(normalizeInviteCode(`https://app.toefly.app/join/${TOKEN}`)).toBe(TOKEN);
    expect(normalizeInviteCode(`http://app.toefly.localhost:5173/join/${TOKEN}?x=1`)).toBe(TOKEN);
    expect(normalizeInviteCode(TOKEN)).toBe(TOKEN);
  });

  it('refuses ambiguous characters and wrong lengths', () => {
    expect(normalizeInviteCode('K7F29QX0')).toBeNull();
    expect(normalizeInviteCode('K7F29QXI')).toBeNull();
    expect(normalizeInviteCode('K7F2')).toBeNull();
    expect(normalizeInviteCode('')).toBeNull();
  });

  it('shows a code as K7F2-9QXA', () => {
    expect(formatInviteCode('K7F29QXA')).toBe('K7F2-9QXA');
  });
});

describe('docs/07 §5.23 auto-publish countdown', () => {
  it('counts hours past 24 and never below zero', () => {
    expect(formatCountdown((31 * 3600 + 12 * 60 + 40) * 1000)).toBe('31:12:40');
    expect(formatCountdown(-5000)).toBe('00:00:00');
  });

  it('turns to warning under 6 hours', () => {
    expect(countdownTone(6 * 3600 * 1000)).toBe('normal');
    expect(countdownTone(6 * 3600 * 1000 - 1)).toBe('warning');
  });
});

describe('US-22.05 dashboard rows', () => {
  const draft = (studentId: string, hours: number): PendingApproval => ({
    weekId: `d-${studentId}-${hours}`,
    weekNo: 2,
    studentId,
    draftGeneratedAt: new Date('2026-12-08T00:00:00Z'),
    approvalDeadline: new Date(Date.UTC(2026, 11, 10, hours)),
    taskCount: 9,
  });

  it('the current week is the running one, else the last published', () => {
    expect(currentWeekOf([summary(1, WeekStatus.Completed, 80), summary(2, WeekStatus.InProgress, 30)])?.weekNo).toBe(
      2,
    );
    expect(currentWeekOf([summary(1, WeekStatus.Completed, 80), summary(2, WeekStatus.Published)])?.weekNo).toBe(2);
    expect(
      currentWeekOf([summary(1, WeekStatus.Completed, 80), summary(2, WeekStatus.AwaitingTutorApproval)])?.weekNo,
    ).toBe(1);
    expect(currentWeekOf([])).toBeUndefined();
  });

  it('joins students, weeks and the soonest draft; the filter keeps drafts awaiting approval', () => {
    const rows = dashboardRows(
      [
        { studentId: 'a', displayName: 'Maria P.' },
        { studentId: 'b', displayName: 'Ivan S.' },
      ],
      new Map([['a', [summary(1, WeekStatus.InProgress, 64)]]]),
      [draft('b', 20), draft('b', 8)],
    );
    expect(rows[0]?.current?.progressPercent).toBe(64);
    expect(rows[0]?.draft).toBeUndefined();
    expect(rows[1]?.draft?.approvalDeadline.getUTCHours()).toBe(8);
    expect(filterRows(rows, 'AWAITING').map((row) => row.studentId)).toEqual(['b']);
    expect(filterRows(rows, 'ALL')).toHaveLength(2);
  });
});

describe('AC-23.01 week editor', () => {
  const week = {
    dayCount: 7,
    status: 'AWAITING_TUTOR_APPROVAL',
    sections: [
      {
        section: 'READING',
        tasks: [
          { taskId: 't2', dayIndex: 1, ordinal: 2, status: 'PENDING' },
          { taskId: 't1', dayIndex: 1, ordinal: 1, status: 'PENDING' },
        ],
      },
      { section: 'SPEAKING', tasks: [{ taskId: 't3', dayIndex: 7, ordinal: 1, status: 'DONE' }] },
    ],
  } as unknown as Week;

  it('puts every task in its day column (1-based), ordered by ordinal; empty days stay', () => {
    const days = tasksByDay(week);
    expect([...days.keys()]).toEqual([1, 2, 3, 4, 5, 6, 7]);
    expect(days.get(1)?.map((task) => task.taskId)).toEqual(['t1', 't2']);
    expect(days.get(7)?.map((task) => task.taskId)).toEqual(['t3']);
    expect(days.get(3)).toEqual([]);
  });

  it('a completed week is read-only; a started task cannot be removed', () => {
    expect(editable({ status: WeekStatus.AwaitingTutorApproval })).toBe(true);
    expect(editable({ status: WeekStatus.InProgress })).toBe(true);
    expect(editable({ status: WeekStatus.Completed })).toBe(false);
    expect(removable({ status: WeekTaskStatus.Pending })).toBe(true);
    expect(removable({ status: WeekTaskStatus.InProgress })).toBe(false);
  });
});

describe('AC-25.01.1 essay anchors', () => {
  const essay = 'Remote work saves time. In my opinion, it is better for most people.';

  it('anchors a selected passage at its first occurrence', () => {
    expect(anchorOf(essay, ' In my opinion ')).toEqual({ start: 24, end: 37, quote: 'In my opinion' });
  });

  it('matches a selection whose line breaks differ from the text', () => {
    const text = 'I already restarted it,\nreinstalled the driver.';
    expect(anchorOf(text, 'restarted it, reinstalled')).toEqual({
      start: 10,
      end: 35,
      quote: 'restarted it,\nreinstalled',
    });
    expect(anchorOf('Cost (in $) is high.', '(in $)')?.start).toBe(5);
  });

  it('ignores an empty selection or one outside the essay', () => {
    expect(anchorOf(essay, '   ')).toBeNull();
    expect(anchorOf(essay, 'not in the text')).toBeNull();
  });
});

describe('problems of the classroom API', () => {
  it('turns a Problem Details answer into its slug and status', async () => {
    const response = new Response(
      JSON.stringify({ type: 'https://toefly.app/problems/seat-limit-reached', detail: 'All seats are taken.' }),
      { status: 409, headers: { 'Content-Type': 'application/problem+json' } },
    );
    const error = await withProblem(() => Promise.reject(new ResponseError(response))).catch((e: unknown) => e);
    expect(problemFrom(error)).toEqual({ status: 409, slug: 'seat-limit-reached', detail: 'All seats are taken.' });
  });

  it('a network failure has status 0', async () => {
    const error = await withProblem(() => Promise.reject(new TypeError('fetch failed'))).catch((e: unknown) => e);
    expect(problemFrom(error)).toEqual({ status: 0, slug: 'network' });
  });
});
