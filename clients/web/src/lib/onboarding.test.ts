import { OnboardingStep } from '@/api/generated';
import {
  examDateError,
  isExamSoon,
  isoDate,
  needsOnboarding,
  nextStep,
  previousStep,
  resumeStep,
  stepNumber,
} from './onboarding';

describe('onboarding steps', () => {
  it('AC-02.04.2 resumes at the first unfilled step', () => {
    expect(resumeStep({ nextStep: undefined })).toBe('consents');
    expect(resumeStep({ nextStep: OnboardingStep.Schedule })).toBe('schedule');
    expect(resumeStep({ nextStep: OnboardingStep.Goal })).toBe('goal');
  });

  it('walks through six steps', () => {
    expect(stepNumber('goal')).toBe(1);
    expect(stepNumber('diagnostic-intro')).toBe(6);
    expect(nextStep('consents')).toBe('diagnostic-intro');
    expect(nextStep('diagnostic-intro')).toBeNull();
    expect(previousStep('goal')).toBeNull();
    expect(previousStep('schedule')).toBe('exam-date');
  });
});

describe('exam date', () => {
  const today = new Date(2026, 10, 5);

  it('AC-02.01.3 rejects past dates and dates more than five years ahead', () => {
    expect(examDateError('2026-11-05', today)).toBe('Pick a date within the next 5 years');
    expect(examDateError('2031-11-06', today)).toBe('Pick a date within the next 5 years');
    expect(examDateError('not-a-date', today)).not.toBeNull();
    expect(examDateError('2031-11-05', today)).toBeNull();
    expect(examDateError('2026-11-06', today)).toBeNull();
  });

  it('warns when the exam is less than a week away', () => {
    expect(isExamSoon('2026-11-10', today)).toBe(true);
    expect(isExamSoon('2026-11-20', today)).toBe(false);
  });

  it('formats local dates', () => {
    expect(isoDate(new Date(2026, 0, 9))).toBe('2026-01-09');
  });
});

describe('who fills the onboarding', () => {
  it('AC-02.04.1: a learner until it is completed', () => {
    expect(needsOnboarding(['STUDENT'], 'IN_PROGRESS')).toBe(true);
    expect(needsOnboarding(['STUDENT'], 'COMPLETED')).toBe(false);
  });

  it('AC-22.01.1: never a tutor account, although every account is also a STUDENT', () => {
    expect(needsOnboarding(['STUDENT', 'TUTOR'], 'NOT_STARTED')).toBe(false);
    expect(needsOnboarding(['ADMIN'], undefined)).toBe(false);
  });

  it('US-28: never an administrator account, although every account is also a STUDENT', () => {
    expect(needsOnboarding(['STUDENT', 'ADMIN'], 'NOT_STARTED')).toBe(false);
  });
});
