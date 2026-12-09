import { describe, expect, it } from 'vitest';
import {
  dueWarning,
  examBase,
  firstOpenStep,
  formatDelta,
  isModuleGone,
  nextOffset,
  previousResult,
  problemCodeOf,
  questionCount,
  questionLabel,
  resultView,
  RunnerMemory,
  secondsLeft,
  sessionTarget,
  silentWarnings,
  stepsOf,
  withOrdinals,
  type KeyValueStore,
  type ResultLike,
} from './exam';

const memoryStore = (): KeyValueStore => {
  const values = new Map<string, string>();
  return {
    getItem: (key) => values.get(key) ?? null,
    setItem: (key, value) => void values.set(key, value),
    removeItem: (key) => void values.delete(key),
  };
};

const result = (overrides: Partial<ResultLike>): ResultLike => ({
  sessionId: crypto.randomUUID(),
  kind: 'MOCK_EXAM',
  provisional: false,
  sections: [],
  ...overrides,
});

describe('server clock (AC-06.02.1)', () => {
  it('counts whole seconds by the server clock and never below zero', () => {
    const deadline = new Date('2026-12-09T10:00:10Z');
    const now = new Date('2026-12-09T10:00:00Z').getTime();
    expect(secondsLeft(deadline, 0, now)).toBe(10);
    expect(secondsLeft(deadline, 4_500, now)).toBe(6);
    expect(secondsLeft(deadline, 60_000, now)).toBe(0);
  });

  it('takes a new server reading only past the 2 s drift', () => {
    expect(nextOffset(null, 300)).toBe(300);
    expect(nextOffset(300, 1_900)).toBe(300);
    expect(nextOffset(300, 2_400)).toBe(2_400);
  });
});

describe('timer warnings (AC-06.02.6)', () => {
  it('warns at 5 min and 1 min once each, the tightest first', () => {
    expect(dueWarning(301, new Set())).toBeNull();
    expect(dueWarning(300, new Set())).toBe(300);
    expect(dueWarning(59, new Set([300]))).toBe(60);
    expect(dueWarning(59, new Set())).toBe(60);
    expect(dueWarning(59, new Set([300, 60]))).toBeNull();
    expect(dueWarning(0, new Set())).toBeNull();
  });

  it('keeps a short module silent for thresholds it starts below', () => {
    expect([...silentWarnings(180)].sort()).toEqual([300]);
    expect(silentWarnings(1_200).size).toBe(0);
  });
});

describe('steps of a module', () => {
  const module = {
    attempts: [
      {
        attemptId: 'a1',
        taskType: 'COMPLETE_THE_WORDS',
        items: [
          { itemId: 'c2', ordinal: 2 },
          { itemId: 'c1', ordinal: 1 },
        ],
      },
      {
        attemptId: 'a2',
        taskType: 'READ_DAILY_LIFE',
        items: [
          { itemId: 'r2', ordinal: 2 },
          { itemId: 'r1', ordinal: 1 },
        ],
      },
    ],
    productions: [{ itemSetId: 's', taskType: 'WRITE_EMAIL', itemOrdinals: [1] }],
  };

  it('shows a cloze set on one screen, one Item per screen otherwise, and one screen per production', () => {
    const steps = stepsOf(module);
    expect(steps).toHaveLength(4);
    expect(steps[0]).toMatchObject({ kind: 'items', itemIndex: null, itemIds: ['c1', 'c2'], questions: 2 });
    expect(steps[1]).toMatchObject({ kind: 'items', itemIds: ['r1'], questions: 1 });
    expect(steps[3]).toMatchObject({ kind: 'production', productionIndex: 0 });
    expect(questionCount(steps)).toBe(5);
  });

  it('numbers questions across the module and from an offset of the router module', () => {
    const steps = stepsOf(module);
    expect(questionLabel(steps, 0)).toEqual({ from: 1, to: 2 });
    expect(questionLabel(steps, 1)).toEqual({ from: 3, to: 3 });
    expect(questionLabel(steps, 2, 20)).toEqual({ from: 24, to: 24 });
  });

  it('resumes on the first screen that is not answered', () => {
    const steps = stepsOf(module);
    expect(firstOpenStep(steps, () => false)).toBe(0);
    expect(firstOpenStep(steps, (id) => ['c1', 'c2', 'r1'].includes(id))).toBe(2);
    expect(firstOpenStep(steps, () => true)).toBe(3);
  });
});

describe('runner memory', () => {
  it('remembers the screen, the numbering and the submissions of a session on the device', () => {
    const storage = memoryStore();
    const memory = new RunnerMemory('s1', storage);
    memory.setStep('m1', 3);
    memory.setOffset('m2', 20);
    memory.setSubmission('m3', 'set', 'sub');
    memory.markSubmitted('sub');
    const again = new RunnerMemory('s1', storage);
    expect(again.step('m1')).toBe(3);
    expect(again.offset('m2')).toBe(20);
    expect(again.submission('m3', 'set')).toBe('sub');
    expect(again.isSubmitted('sub')).toBe(true);
    expect(new RunnerMemory('s2', storage).step('m1')).toBeNull();
  });

  it('keeps one creation key per production', () => {
    const memory = new RunnerMemory('s1', memoryStore());
    const first = memory.creationKey('m', 'set', () => 'k1');
    expect(memory.creationKey('m', 'set', () => 'k2')).toBe(first);
    memory.clear();
    expect(memory.creationKey('m', 'set', () => 'k3')).toBe('k3');
  });
});

describe('problems of mockexam-service (docs/05 §6.9)', () => {
  it('reads the code or the type slug', () => {
    expect(problemCodeOf({ code: 'EXAM_MODULE_LOCKED' })).toBe('exam-module-locked');
    expect(problemCodeOf({ type: 'https://toefly.app/problems/attempt-time-expired' })).toBe('attempt-time-expired');
    expect(problemCodeOf(null)).toBeNull();
  });

  it('treats an expired or locked module as gone', () => {
    expect(isModuleGone('attempt-time-expired')).toBe(true);
    expect(isModuleGone('exam-module-locked')).toBe(true);
    expect(isModuleGone('exam-session-closed')).toBe(false);
  });
});

describe('score report (US-12.03)', () => {
  it('shows bands, CEFR, raw scores and the reached module; PENDING sections have no band (AC-12.03.3)', () => {
    const view = resultView(
      result({
        provisional: true,
        sections: [
          { section: 'READING', status: 'SCORED', band: 5, rawScore: 31, maxScore: 35, level: 'UPPER' },
          { section: 'LISTENING', status: 'SCORED', band: 4.5, rawScore: 28, maxScore: 35, level: 'LOWER' },
          { section: 'WRITING', status: 'PENDING' },
          { section: 'SPEAKING', status: 'SKIPPED' },
        ],
      }),
    );
    expect(view.pending).toBe(true);
    expect(view.overall).toBeNull();
    expect(view.sections.map((s) => s.state)).toEqual(['scored', 'scored', 'pending', 'skipped']);
    expect(view.sections[0]).toMatchObject({ bandText: '5.0', cefr: 'C1', raw: '31/35', level: 'UPPER' });
    expect(view.sections[2]).toMatchObject({ band: null, bandText: '—', cefr: null });
  });

  it('derives CEFR and the comparable 0–120 from the overall band and compares with the previous result', () => {
    const before = result({ overall: 4, completedAt: new Date('2026-11-01') });
    const now = result({ overall: 4.5, completedAt: new Date('2026-12-01') });
    const view = resultView(now, before);
    expect(view).toMatchObject({ overallText: '4.5', cefr: 'B2', comparable: 84, delta: 0.5 });
    expect(formatDelta(0.5)).toBe('+0.5');
    expect(formatDelta(-1)).toBe('−1.0');
    expect(formatDelta(0)).toBe('±0.0');
  });

  it('compares a mock exam with the last mock exam, else with the diagnostic', () => {
    const diagnostic = result({ kind: 'DIAGNOSTIC', overall: 3.5, completedAt: new Date('2026-10-01') });
    const first = result({ overall: 4, completedAt: new Date('2026-11-01') });
    const second = result({ overall: 4.5, completedAt: new Date('2026-12-01') });
    expect(previousResult(second, [second, first, diagnostic])).toBe(first);
    expect(previousResult(first, [second, first, diagnostic])).toBe(diagnostic);
    expect(previousResult(diagnostic, [second, first, diagnostic])).toBeNull();
  });
});

describe('routing of a session', () => {
  it('leads to the runner, the result or the intro', () => {
    expect(sessionTarget('IN_PROGRESS')).toBe('runner');
    expect(sessionTarget('AWAITING_EVALUATION')).toBe('result');
    expect(sessionTarget('COMPLETED')).toBe('result');
    expect(sessionTarget('ABANDONED')).toBe('intro');
    expect(examBase('DIAGNOSTIC')).toBe('/diagnostic');
    expect(examBase('MOCK_EXAM')).toBe('/exams');
  });

  it('plays only the Items of itemOrdinals of a set (docs/03 §9.1)', () => {
    const set = { itemCount: 3, payload: { items: [{ ordinal: 1 }, { ordinal: 2 }, { ordinal: 3 }] } };
    expect(withOrdinals(set, [1, 3])).toEqual({ itemCount: 2, payload: { items: [{ ordinal: 1 }, { ordinal: 3 }] } });
    expect(withOrdinals(set, [])).toBe(set);
  });
});
