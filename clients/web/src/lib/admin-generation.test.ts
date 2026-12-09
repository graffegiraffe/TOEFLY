import { describe, expect, it } from 'vitest';
import { GenerationJobStatus, ReportVerdict } from '@/api/generated/contentfactory';
import { canRetry, isFinal, jobTone, percent, reviewReasons, solverLines, violations } from './admin-generation';

const report = {
  stages: [
    {
      stage: 'RULE_CHECK',
      passed: false,
      details: {
        schema: ['$.items: fewer than 4 items'],
        violations: [
          { code: 'profile.fkgl', severity: 'WARN', detail: 'fkgl 7.73 is outside 8.25–15.25' },
          { code: 'questions.count', severity: 'FAIL', detail: 'This task has exactly 4 questions.' },
        ],
      },
    },
    {
      stage: 'SOLVING',
      passed: true,
      details: { items: [{ itemOrdinal: 1, answer: 'survive', confidence: 0.92, verdict: 'PASS', agreed: true }] },
    },
    { stage: 'PUBLISHING', passed: true, details: { reasons: ['trust: new prompt version (CANARY)'] } },
  ],
  verdict: ReportVerdict.Warn,
};

describe('generation jobs (docs/05 §6.3)', () => {
  it('says whether a job runs, is done or failed', () => {
    expect(jobTone(GenerationJobStatus.Solving)).toBe('running');
    expect(jobTone(GenerationJobStatus.Completed)).toBe('done');
    expect(jobTone(GenerationJobStatus.Partial)).toBe('partial');
    expect(jobTone(GenerationJobStatus.Failed)).toBe('failed');
    expect(isFinal(GenerationJobStatus.Accepted)).toBe(false);
    expect(isFinal(GenerationJobStatus.Completed)).toBe(true);
  });

  it('offers a retry only for finished jobs with unpublished sets', () => {
    expect(canRetry(GenerationJobStatus.Failed)).toBe(true);
    expect(canRetry(GenerationJobStatus.Partial)).toBe(true);
    expect(canRetry(GenerationJobStatus.Completed)).toBe(false);
    expect(canRetry(GenerationJobStatus.Generating)).toBe(false);
  });

  it('lists schema problems and hard rules before soft ones', () => {
    expect(violations(report).map((line) => line.severity)).toEqual(['FAIL', 'FAIL', 'WARN']);
    expect(violations(report)[0]?.detail).toContain('fewer than 4 items');
    expect(violations({ stages: [] })).toEqual([]);
  });

  it('reads the solver lines and the reasons for review', () => {
    expect(solverLines(report)).toHaveLength(1);
    expect(reviewReasons(report)).toEqual(['trust: new prompt version (CANARY)']);
    expect(reviewReasons({ reasons: ['audio: not synthesised and checked yet'] })).toHaveLength(1);
    expect(reviewReasons({})).toEqual([]);
  });

  it('formats shares', () => {
    expect(percent(0.875)).toBe('88%');
    expect(percent(null)).toBe('—');
  });
});
