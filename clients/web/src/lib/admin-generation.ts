import type { GenerationJobStatus, StageResult, ValidationReport } from '@/api/generated/contentfactory';

/** Final states of a job (docs/00-README.md §5.5); the others are stages in progress. */
const FINAL = new Set<string>(['COMPLETED', 'PARTIAL', 'FAILED']);

export type Tone = 'done' | 'partial' | 'failed' | 'running';

export function jobTone(status: GenerationJobStatus): Tone {
  switch (status) {
    case 'COMPLETED':
      return 'done';
    case 'PARTIAL':
      return 'partial';
    case 'FAILED':
      return 'failed';
    default:
      return 'running';
  }
}

export function isFinal(status: GenerationJobStatus): boolean {
  return FINAL.has(status);
}

/** Only finished jobs with unpublished slots go back to the queue (docs/05 §6.3, 409 otherwise). */
export function canRetry(status: GenerationJobStatus): boolean {
  return status === 'FAILED' || status === 'PARTIAL';
}

export interface ViolationLine {
  code: string;
  severity: 'FAIL' | 'WARN';
  detail: string;
}

/** Violations of the RULE_CHECK stage, hard ones first. */
export function violations(report: Pick<ValidationReport, 'stages'>): ViolationLine[] {
  const rules = report.stages.find((stage) => stage.stage === 'RULE_CHECK');
  const raw = (rules?.details?.violations ?? []) as ViolationLine[];
  const schema = ((rules?.details?.schema ?? []) as string[]).map((detail) => ({
    code: 'schema',
    severity: 'FAIL' as const,
    detail,
  }));
  return [...schema, ...raw].sort((a, b) => (a.severity === b.severity ? 0 : a.severity === 'FAIL' ? -1 : 1));
}

export interface SolverLine {
  itemOrdinal: number;
  answer: string;
  confidence: number;
  verdict: string;
  agreed: boolean;
}

export function solverLines(report: Pick<ValidationReport, 'stages'>): SolverLine[] {
  const solving = report.stages.find((stage) => stage.stage === 'SOLVING');
  return (solving?.details?.items ?? []) as SolverLine[];
}

/** The reasons a set waits for review (docs/08 §8.8), from the PUBLISHING stage or the generation block. */
export function reviewReasons(source: { stages?: StageResult[]; reasons?: unknown }): string[] {
  if (Array.isArray(source.reasons)) {
    return source.reasons as string[];
  }
  const publishing = source.stages?.find((stage) => stage.stage === 'PUBLISHING');
  return (publishing?.details?.reasons ?? []) as string[];
}

/** A fresh Idempotency-Key for one press of "Generate". */
export function newRequestKey(): string {
  return crypto.randomUUID();
}

/** `0.55` → `55%`; `null` → `—`. */
export function percent(value: number | null | undefined): string {
  return value === null || value === undefined ? '—' : `${Math.round(value * 100)}%`;
}
