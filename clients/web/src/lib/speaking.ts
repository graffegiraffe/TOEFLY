// Speaking content helpers (docs/03 §4.11–4.12, docs/07 §3.8 / §3.14 / §5.9 items 11–12).

import type { AssessedWord } from '@/api/generated/speech';
import type { ItemSet } from '@/api/generated/content';

export const SPEAKING_TYPES = ['LISTEN_AND_REPEAT', 'TAKE_AN_INTERVIEW'] as const;
export type SpeakingType = (typeof SPEAKING_TYPES)[number];

export function isSpeakingType(taskType: string | null | undefined): taskType is SpeakingType {
  return (SPEAKING_TYPES as readonly string[]).includes(taskType ?? '');
}

export function isListenAndRepeat(taskType: string | null | undefined): boolean {
  return taskType === 'LISTEN_AND_REPEAT';
}

export function isInterview(taskType: string | null | undefined): boolean {
  return taskType === 'TAKE_AN_INTERVIEW';
}

export interface AudioRef {
  url?: string;
  durationSeconds?: number;
  origin?: string;
  accent?: string;
}

export interface SpeakingItem {
  itemId: string;
  ordinal: number;
  text: string;
  wordCount?: number;
  audio?: AudioRef;
  responseSeconds: number;
  questionType?: string;
  modelAnswer?: { text?: string; source?: string; audio?: AudioRef };
}

export interface SpeakingStimulus {
  scenario?: string;
  scenarioAudio?: AudioRef;
  imageUrl?: string;
  interviewer?: { name?: string; voice?: string };
}

export interface SpeakingContent {
  stimulus: SpeakingStimulus;
  items: SpeakingItem[];
}

/** Default Listen and Repeat window from docs/03 §4.11 when the payload omits responseSeconds. */
export function defaultResponseSeconds(wordCount: number): number {
  return Math.min(12, Math.max(8, 6 + Math.ceil(0.4 * wordCount)));
}

function asRecord(value: unknown): Record<string, unknown> | undefined {
  return value && typeof value === 'object' && !Array.isArray(value) ? (value as Record<string, unknown>) : undefined;
}

function audioOf(value: unknown): AudioRef | undefined {
  const node = asRecord(value);
  if (!node) return undefined;
  return {
    url: typeof node.url === 'string' ? node.url : undefined,
    durationSeconds: typeof node.durationSeconds === 'number' ? node.durationSeconds : undefined,
    origin: typeof node.origin === 'string' ? node.origin : undefined,
    accent: typeof node.accent === 'string' ? node.accent : undefined,
  };
}

function imageUrlOf(value: unknown): string | undefined {
  const node = asRecord(value);
  if (!node) return undefined;
  if (typeof node.url === 'string') return node.url;
  if (typeof node.src === 'string') return node.src;
  return undefined;
}

/** Parses a Speaking item set; items without a stamped itemId are skipped. */
export function speakingContentOf(itemSet: ItemSet | undefined): SpeakingContent {
  const payload = asRecord(itemSet?.payload);
  const stimulusNode = asRecord(payload?.stimulus);
  const rawItems = Array.isArray(payload?.items) ? payload.items : [];
  const items: SpeakingItem[] = [];
  for (const entry of rawItems) {
    const node = asRecord(entry);
    if (!node || typeof node.itemId !== 'string' || typeof node.ordinal !== 'number') continue;
    const text = typeof node.text === 'string' ? node.text : '';
    const wordCount =
      typeof node.wordCount === 'number' ? node.wordCount : text.trim().split(/\s+/).filter(Boolean).length;
    const responseSeconds =
      typeof node.responseSeconds === 'number'
        ? node.responseSeconds
        : itemSet?.taskType === 'TAKE_AN_INTERVIEW'
          ? 45
          : defaultResponseSeconds(wordCount);
    const model = asRecord(node.modelAnswer);
    items.push({
      itemId: node.itemId,
      ordinal: node.ordinal,
      text,
      wordCount,
      audio: audioOf(node.audio),
      responseSeconds,
      questionType: typeof node.questionType === 'string' ? node.questionType : undefined,
      modelAnswer: model
        ? {
            text: typeof model.text === 'string' ? model.text : undefined,
            source: typeof model.source === 'string' ? model.source : undefined,
            audio: audioOf(model.audio),
          }
        : undefined,
    });
  }
  items.sort((a, b) => a.ordinal - b.ordinal);
  return {
    stimulus: {
      scenario: typeof stimulusNode?.scenario === 'string' ? stimulusNode.scenario : undefined,
      scenarioAudio: audioOf(stimulusNode?.scenarioAudio),
      imageUrl: imageUrlOf(stimulusNode?.image),
      interviewer: (() => {
        const interviewer = asRecord(stimulusNode?.interviewer);
        if (!interviewer) return undefined;
        return {
          name: typeof interviewer.name === 'string' ? interviewer.name : undefined,
          voice: typeof interviewer.voice === 'string' ? interviewer.voice : undefined,
        };
      })(),
    },
    items,
  };
}

export type WordTone = 'ok' | 'warn' | 'bad' | 'omission' | 'insertion';

export interface HighlightWord {
  word: string;
  tone: WordTone;
  accuracy?: number;
  phonemes?: { ipa: string; score: number }[];
  offsetMs?: number;
  durationMs?: number;
}

/** Maps Azure / speech-service word rows to PronunciationText tones (docs/07 §3.14). */
export function highlightWords(words: readonly AssessedWord[] | undefined | null): HighlightWord[] {
  if (!words?.length) return [];
  return words.map((word) => {
    const error = (word.errorType ?? '').toUpperCase();
    let tone: WordTone = 'ok';
    if (error.includes('OMISSION') || error === 'Omission') tone = 'omission';
    else if (error.includes('INSERTION') || error === 'Insertion') tone = 'insertion';
    else if (word.accuracy < 60) tone = 'bad';
    else if (word.accuracy < 80) tone = 'warn';
    return {
      word: word.word,
      tone,
      accuracy: word.accuracy,
      phonemes: word.phonemes?.map((phoneme) => ({ ipa: phoneme.ipa, score: phoneme.score })),
      offsetMs: word.offsetMs,
      durationMs: word.durationMs,
    };
  });
}

/** Phonemes with accuracy under 60, unique, for the "Sounds to practice" strip. */
export function weakPhonemes(words: readonly HighlightWord[]): string[] {
  const seen = new Set<string>();
  const out: string[] = [];
  for (const word of words) {
    for (const phoneme of word.phonemes ?? []) {
      if (phoneme.score < 60 && !seen.has(phoneme.ipa)) {
        seen.add(phoneme.ipa);
        out.push(phoneme.ipa);
      }
    }
  }
  return out;
}

const RESPONSES_KEY = (submissionId: string) => `toefly.speaking.responses.${submissionId}`;

export interface StoredResponse {
  itemId: string;
  ordinal: number;
  recordingId: string;
}

/** Submission DTO has no responses yet: keep recording ids for the review screen. */
export function saveSpeakingResponses(submissionId: string, responses: readonly StoredResponse[]): void {
  try {
    sessionStorage.setItem(RESPONSES_KEY(submissionId), JSON.stringify(responses));
  } catch {
    // private mode / quota — review still shows the rubric without per-item audio
  }
}

export function loadSpeakingResponses(submissionId: string): StoredResponse[] {
  try {
    const raw = sessionStorage.getItem(RESPONSES_KEY(submissionId));
    if (!raw) return [];
    const parsed = JSON.parse(raw) as StoredResponse[];
    return Array.isArray(parsed) ? parsed.filter((row) => row?.itemId && row?.recordingId) : [];
  } catch {
    return [];
  }
}

export const SPEAKING_CRITERIA = ['accuracy', 'pronunciation', 'delivery', 'languageUse', 'topicDevelopment'] as const;
