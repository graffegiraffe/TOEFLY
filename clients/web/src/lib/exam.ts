// Diagnostic and mock exam logic without React (docs/07-ux-ui.md §5.4, §5.12; docs/02 US-06.02, EP-03, EP-12).

import { cefrOf, comparableScore, formatBand } from './band';
import { layoutOf } from './practice/layout';

export type ExamKindName = 'DIAGNOSTIC' | 'MOCK_EXAM';
export type ExamSectionName = 'READING' | 'LISTENING' | 'WRITING' | 'SPEAKING';

export const EXAM_SECTIONS: readonly ExamSectionName[] = ['READING', 'LISTENING', 'WRITING', 'SPEAKING'];

/** Planned minutes per section for the intro screens (AC-03.01.1, docs/02 §12.0). */
export const SECTION_MINUTES: Record<ExamKindName, Record<ExamSectionName, number>> = {
  DIAGNOSTIC: { READING: 7, LISTENING: 6, WRITING: 9, SPEAKING: 3 },
  MOCK_EXAM: { READING: 20, LISTENING: 18, WRITING: 23, SPEAKING: 8 },
};

/** 5 min and 1 min warnings before the end of a module (AC-06.02.6). */
export const WARNING_SECONDS = [300, 60] as const;

/** The client re-reads the module every 15 s and fixes a drift over 2 s in favour of the server (AC-06.02.1). */
export const SYNC_MS = 15_000;
export const DRIFT_MS = 2_000;

/** Productions are sent to assessment-service a little before the deadline, so the module still accepts them. */
export const PRODUCTION_LEAD_SECONDS = 3;

// ───────────────────────── server clock ─────────────────────────

/** Offset of the server clock against the device clock, in ms: server = device + offset. */
export function clockOffset(serverTime: Date, receivedAt: number): number {
  return serverTime.getTime() - receivedAt;
}

/** Whole seconds left until the deadline by the server clock; never negative. */
export function secondsLeft(deadlineAt: Date, offsetMs: number, now: number = Date.now()): number {
  return Math.max(0, Math.ceil((deadlineAt.getTime() - (now + offsetMs)) / 1000));
}

/** A new reading of the server clock replaces the current one only when they differ by more than 2 s. */
export function nextOffset(current: number | null, measured: number): number {
  if (current === null) return measured;
  return Math.abs(measured - current) > DRIFT_MS ? measured : current;
}

/**
 * The warning to show for this many seconds left: the tightest of 300 and 60 not shown yet; null otherwise. A module
 * shorter than a threshold never warns for it (the caller starts with those as shown, see `silentWarnings`).
 */
export function dueWarning(left: number, shown: ReadonlySet<number>): number | null {
  if (left <= 0) return null;
  const due = WARNING_SECONDS.filter((threshold) => left <= threshold && !shown.has(threshold));
  return due.length ? Math.min(...due) : null;
}

/** Thresholds a module of this length should not announce: it starts below them. */
export function silentWarnings(timeLimitSeconds: number): Set<number> {
  return new Set(WARNING_SECONDS.filter((threshold) => timeLimitSeconds <= threshold));
}

// ───────────────────────── steps of a module ─────────────────────────

export interface ModuleShape {
  attempts: { attemptId: string; taskType: string; items: { itemId: string; ordinal: number }[] }[];
  productions: { itemSetId: string; taskType: string; itemOrdinals: number[] }[];
}

/**
 * One screen of the runner. A step-by-step task (MCQ, Build a Sentence) shows one Item per screen; a cloze paragraph
 * shows its whole set; a production is one Writing or Speaking task.
 */
export type ExamStep =
  | { kind: 'items'; attemptIndex: number; itemIndex: number | null; itemIds: string[]; questions: number }
  | { kind: 'production'; productionIndex: number; questions: number };

export function stepsOf(module: ModuleShape): ExamStep[] {
  const steps: ExamStep[] = [];
  module.attempts.forEach((attempt, attemptIndex) => {
    const items = [...attempt.items].sort((a, b) => a.ordinal - b.ordinal);
    if (layoutOf(attempt.taskType) === 'step') {
      items.forEach((item, itemIndex) =>
        steps.push({ kind: 'items', attemptIndex, itemIndex, itemIds: [item.itemId], questions: 1 }),
      );
    } else {
      steps.push({
        kind: 'items',
        attemptIndex,
        itemIndex: null,
        itemIds: items.map((item) => item.itemId),
        questions: items.length,
      });
    }
  });
  module.productions.forEach((_production, productionIndex) =>
    steps.push({ kind: 'production', productionIndex, questions: 1 }),
  );
  return steps;
}

/** Questions of the module: Items of the closed tasks plus one per production. */
export function questionCount(steps: readonly ExamStep[]): number {
  return steps.reduce((sum, step) => sum + step.questions, 0);
}

/** First question number of a step, counted from `offset` (numbering runs on across the router and second module). */
export function questionNumber(steps: readonly ExamStep[], index: number, offset = 0): number {
  return offset + steps.slice(0, index).reduce((sum, step) => sum + step.questions, 0) + 1;
}

/** "Question 12" or "Questions 1–10" for a cloze set. */
export function questionLabel(steps: readonly ExamStep[], index: number, offset = 0): { from: number; to: number } {
  const from = questionNumber(steps, index, offset);
  return { from, to: from + Math.max(1, steps[index]?.questions ?? 1) - 1 };
}

/** Index of the first step that is not fully answered, for a resume without a stored position. */
export function firstOpenStep(steps: readonly ExamStep[], answered: (itemId: string) => boolean): number {
  const index = steps.findIndex((step) => step.kind === 'production' || step.itemIds.some((id) => !answered(id)));
  return index === -1 ? Math.max(0, steps.length - 1) : index;
}

// ───────────────────────── local memory of the runner ─────────────────────────

export interface KeyValueStore {
  getItem(key: string): string | null;
  setItem(key: string, value: string): void;
  removeItem(key: string): void;
}

function store(): KeyValueStore | null {
  try {
    return typeof localStorage === 'undefined' ? null : localStorage;
  } catch {
    return null;
  }
}

function read<T>(key: string, fallback: T, storage: KeyValueStore | null): T {
  try {
    const raw = storage?.getItem(key);
    return raw ? (JSON.parse(raw) as T) : fallback;
  } catch {
    return fallback;
  }
}

function write(key: string, value: unknown, storage: KeyValueStore | null): void {
  try {
    storage?.setItem(key, JSON.stringify(value));
  } catch {
    // the server keeps the answers; the position is a convenience
  }
}

/**
 * What the runner remembers on this device: the screen of each module (resume "from the current Item"), the
 * numbering offset of each module, and the Writing/Speaking submissions created for the session.
 */
export class RunnerMemory {
  constructor(
    private readonly sessionId: string,
    private readonly storage: KeyValueStore | null = store(),
  ) {}

  private get key(): string {
    return `toefly.exam.${this.sessionId}`;
  }

  private get state(): {
    steps: Record<string, number>;
    offsets: Record<string, number>;
    submissions: Record<string, string>;
    keys: Record<string, string>;
    submitted: string[];
  } {
    return read(this.key, { steps: {}, offsets: {}, submissions: {}, keys: {}, submitted: [] }, this.storage);
  }

  private update(change: (state: RunnerMemory['state']) => void): void {
    const state = this.state;
    change(state);
    write(this.key, state, this.storage);
  }

  step(moduleId: string): number | null {
    return this.state.steps[moduleId] ?? null;
  }

  setStep(moduleId: string, step: number): void {
    this.update((state) => {
      state.steps[moduleId] = step;
    });
  }

  offset(moduleId: string): number {
    return this.state.offsets[moduleId] ?? 0;
  }

  setOffset(moduleId: string, offset: number): void {
    this.update((state) => {
      state.offsets[moduleId] = offset;
    });
  }

  /** The submission created for a production (key: module + item set). */
  submission(moduleId: string, itemSetId: string): string | null {
    return this.state.submissions[`${moduleId}:${itemSetId}`] ?? null;
  }

  setSubmission(moduleId: string, itemSetId: string, submissionId: string): void {
    this.update((state) => {
      state.submissions[`${moduleId}:${itemSetId}`] = submissionId;
    });
  }

  /** A stable Idempotency-Key for creating the submission of a production, so a retry does not create a second. */
  creationKey(moduleId: string, itemSetId: string, make: () => string): string {
    const id = `${moduleId}:${itemSetId}`;
    const existing = this.state.keys[id];
    if (existing) return existing;
    const key = make();
    this.update((state) => {
      state.keys[id] = key;
    });
    return key;
  }

  isSubmitted(submissionId: string): boolean {
    return this.state.submitted.includes(submissionId);
  }

  markSubmitted(submissionId: string): void {
    this.update((state) => {
      if (!state.submitted.includes(submissionId)) state.submitted.push(submissionId);
    });
  }

  clear(): void {
    try {
      this.storage?.removeItem(this.key);
    } catch {
      // nothing to clear
    }
  }
}

// ───────────────────────── problems ─────────────────────────

/** Problem codes of mockexam-service (docs/05 §6.9) in kebab case, from `type` or `code`. */
export type ExamProblem =
  | 'exam-session-active'
  | 'exam-module-locked'
  | 'attempt-time-expired'
  | 'exam-session-closed'
  | 'exam-result-not-ready'
  | 'entitlement-required'
  | 'exam-pool-exhausted'
  | 'dependency-unavailable';

export function problemCodeOf(body: unknown): string | null {
  if (!body || typeof body !== 'object') return null;
  const problem = body as { type?: unknown; code?: unknown };
  if (typeof problem.code === 'string' && problem.code) return problem.code.toLowerCase().replaceAll('_', '-');
  if (typeof problem.type === 'string') return problem.type.split('/').filter(Boolean).at(-1) ?? null;
  return null;
}

/** The module on screen is no longer the current one: its time ran out or it was already handed in. */
export function isModuleGone(code: string | null): boolean {
  return code === 'attempt-time-expired' || code === 'exam-module-locked';
}

// ───────────────────────── result ─────────────────────────

export interface SectionResultLike {
  section: string;
  status: 'SCORED' | 'PENDING' | 'SKIPPED';
  band?: number | null;
  cefr?: string | null;
  rawScore?: number | null;
  maxScore?: number | null;
  level?: string | null;
}

export interface ResultLike {
  sessionId: string;
  kind: string;
  provisional: boolean;
  sections: SectionResultLike[];
  overall?: number | null;
  cefr?: string | null;
  comparable0to120?: number | null;
  completedAt?: Date | null;
  startedAt?: Date;
}

export interface SectionRow {
  section: ExamSectionName;
  state: 'scored' | 'pending' | 'skipped';
  band: number | null;
  bandText: string;
  cefr: string | null;
  raw: string | null;
  /** The second module Reading/Listening reached; null for linear sections and the diagnostic. */
  level: 'LOWER' | 'UPPER' | null;
}

export interface ResultView {
  overall: number | null;
  overallText: string;
  cefr: string | null;
  comparable: number | null;
  pending: boolean;
  sections: SectionRow[];
  /** Overall change against the previous result, when both have one. */
  delta: number | null;
}

function formatRaw(raw: number | null | undefined, max: number | null | undefined): string | null {
  if (raw === null || raw === undefined) return null;
  const value = Number.isInteger(raw) ? String(raw) : raw.toFixed(1);
  return max === null || max === undefined ? value : `${value}/${Number.isInteger(max) ? max : max.toFixed(1)}`;
}

/**
 * The score report of a session: the four sections in exam order, PENDING sections without a band (AC-12.03.3),
 * the overall only when the service gave one, CEFR and the comparable 0–120 derived from the band if missing.
 */
export function resultView(result: ResultLike, previous?: ResultLike | null): ResultView {
  const sections = EXAM_SECTIONS.map((section): SectionRow => {
    const row = result.sections.find((entry) => entry.section === section);
    const scored = row?.status === 'SCORED' && row.band !== null && row.band !== undefined;
    const band = scored ? row.band! : null;
    return {
      section,
      state: row?.status === 'SKIPPED' ? 'skipped' : scored ? 'scored' : 'pending',
      band,
      bandText: band === null ? '—' : formatBand(band),
      cefr: band === null ? null : (row?.cefr ?? cefrOf(band)),
      raw: scored ? formatRaw(row?.rawScore, row?.maxScore) : null,
      level: row?.level === 'LOWER' || row?.level === 'UPPER' ? row.level : null,
    };
  });
  const overall = result.overall ?? null;
  const comparable =
    result.comparable0to120 ?? (overall !== null && Number.isInteger(overall * 2) ? comparableScore(overall) : null);
  const before = previous?.overall ?? null;
  return {
    overall,
    overallText: overall === null ? '—' : formatBand(overall),
    cefr: overall === null ? null : (result.cefr ?? cefrOf(overall)),
    comparable: overall === null ? null : comparable,
    pending: result.provisional || overall === null,
    sections,
    delta: overall !== null && before !== null && previous?.sessionId !== result.sessionId ? overall - before : null,
  };
}

/** "+1.0", "−0.5", "±0.0". */
export function formatDelta(delta: number): string {
  if (delta === 0) return '±0.0';
  return `${delta > 0 ? '+' : '−'}${Math.abs(delta).toFixed(1)}`;
}

/**
 * The result to compare with: the newest finished result of the same kind before this one, else (for a mock exam)
 * the latest diagnostic. `history` is newest first, as the API returns it.
 */
export function previousResult<T extends ResultLike>(current: T, history: readonly T[]): T | null {
  const when = (result: T) => (result.completedAt ?? result.startedAt)?.getTime() ?? 0;
  const done = history.filter(
    (result) => result.sessionId !== current.sessionId && result.overall !== null && result.overall !== undefined,
  );
  const earlier = done.filter((result) => when(result) <= when(current) || when(current) === 0);
  return (
    earlier.find((result) => result.kind === current.kind) ??
    (current.kind === 'MOCK_EXAM' ? (earlier.find((result) => result.kind === 'DIAGNOSTIC') ?? null) : null)
  );
}

/** Where a session leads: the runner while it runs, the result once handed in, the intro after an abandonment. */
export function sessionTarget(status: string): 'runner' | 'result' | 'intro' {
  if (status === 'IN_PROGRESS') return 'runner';
  if (status === 'AWAITING_EVALUATION' || status === 'COMPLETED') return 'result';
  return 'intro';
}

/** Base path of the screens of a kind. */
export function examBase(kind: string): '/diagnostic' | '/exams' {
  return kind === 'DIAGNOSTIC' ? '/diagnostic' : '/exams';
}

/** The diagnostic plays a part of a set (docs/03 §9.1): only the Items of `itemOrdinals`; empty keeps all. */
export function withOrdinals<T extends { itemCount: number; payload?: unknown }>(
  itemSet: T,
  ordinals: readonly number[],
): T {
  if (!ordinals.length) return itemSet;
  const payload = itemSet.payload as { items?: { ordinal?: number }[] } | undefined;
  if (!payload || !Array.isArray(payload.items)) return itemSet;
  const keep = new Set(ordinals);
  const items = payload.items.filter((item) => keep.has(item.ordinal ?? -1));
  return { ...itemSet, itemCount: items.length, payload: { ...payload, items } };
}
