import type { Page, Route } from '@playwright/test';
import { API } from './practice-stub';

/**
 * Assessment, speech and interview-session stubs for both Speaking tasks (docs/05 §6.5–6.6). The browser records
 * with the real WAV recorder from Chrome's fake microphone; short response windows keep the run under a minute.
 */
type Json = Record<string, unknown>;

export const SUBMISSION_ID = '51000000-0000-4000-8000-000000000001';
export const ITEM_IDS = [
  '51000000-0000-4000-8000-000000000101',
  '51000000-0000-4000-8000-000000000102',
  '51000000-0000-4000-8000-000000000103',
  '51000000-0000-4000-8000-000000000104',
  '51000000-0000-4000-8000-000000000105',
  '51000000-0000-4000-8000-000000000106',
  '51000000-0000-4000-8000-000000000107',
] as const;

const SENTENCES = [
  'Welcome to our office kitchen and break area.',
  'You can store your lunch inside the refrigerator.',
  'Please label your food so everyone knows who it belongs to.',
  'The coffee maker and microwave are available for everyone to use.',
  'Remember to clean up after yourself and leave the counters tidy.',
  'We keep extra cups and utensils in the cabinets above the sink.',
  'At the end of the day, check that all appliances are turned off.',
];

const SILENT_WAV = 'data:audio/wav;base64,UklGRiQAAABXQVZFZm10IBAAAAABAAEAQB8AAEAfAAABAAgAZGF0YQAAAAA=';

export const LISTEN_AND_REPEAT_SET: Json & { id: string } = {
  id: '51000000-0000-4000-8000-000000000010',
  version: 1,
  taskType: 'LISTEN_AND_REPEAT',
  section: 'SPEAKING',
  examFormat: 'TOEFL_2026',
  topic: 'office kitchen',
  itemCount: 7,
  estimatedMinutes: 3,
  status: 'APPROVED',
  source: { code: 'TOEFLY', title: 'TOEFLY fixtures', attribution: 'Written by the Toefly team' },
  payload: {
    stimulus: {
      scenario: 'You are welcoming new employees to the office kitchen. Listen and repeat what they say.',
      scenarioAudio: { url: SILENT_WAV, origin: 'TTS', accent: 'US', durationSeconds: 0.2 },
    },
    items: SENTENCES.map((text, index) => ({
      ordinal: index + 1,
      itemId: ITEM_IDS[index],
      text,
      wordCount: text.split(/\s+/).length,
      responseSeconds: 1,
      audio: { url: SILENT_WAV, origin: 'TTS', accent: 'US', durationSeconds: 0.2 },
    })),
  },
};

export const INTERVIEW_ITEM_IDS = [
  '51000000-0000-4000-8000-000000000201',
  '51000000-0000-4000-8000-000000000202',
  '51000000-0000-4000-8000-000000000203',
  '51000000-0000-4000-8000-000000000204',
] as const;

const QUESTIONS = [
  { kind: 'PERSONAL_EXPERIENCE', text: 'Tell me about a time you helped a classmate with a project.' },
  { kind: 'PREFERENCE', text: 'Do you prefer studying alone or in a group? Why?' },
  { kind: 'FUTURE_OPINION', text: 'Will online classes replace campus lectures in the future?' },
  { kind: 'ABSTRACT_OPINION', text: 'Why do some people find teamwork harder than working alone?' },
];

const ANSWERS = [
  'Last term I helped my roommate with a chemistry project because she missed two classes.',
  'I prefer a small group because we can explain ideas to each other and stay motivated.',
  'I think online classes will grow, but campus lectures will stay for labs and discussion.',
  'Teamwork is harder when people have different schedules and nobody leads the group.',
];

export const INTERVIEW_SET: Json & { id: string } = {
  id: '51000000-0000-4000-8000-000000000020',
  version: 1,
  taskType: 'TAKE_AN_INTERVIEW',
  section: 'SPEAKING',
  examFormat: 'TOEFL_2026',
  topic: 'study habits',
  itemCount: 4,
  estimatedMinutes: 4,
  status: 'APPROVED',
  source: LISTEN_AND_REPEAT_SET.source,
  payload: {
    stimulus: {
      scenario: 'A researcher from the university is interviewing students about their study habits.',
      scenarioAudio: { url: SILENT_WAV, origin: 'TTS', accent: 'US', durationSeconds: 0.2 },
    },
    items: QUESTIONS.map((question, index) => ({
      ordinal: index + 1,
      itemId: INTERVIEW_ITEM_IDS[index],
      questionType: question.kind,
      text: question.text,
      responseSeconds: 1,
      audio: { url: SILENT_WAV, origin: 'TTS', accent: 'US', durationSeconds: 0.2 },
      modelAnswer: {
        text: ANSWERS[index],
        source: 'TOEFLY',
        audio: { url: SILENT_WAV, origin: 'TTS', accent: 'US', durationSeconds: 0.2 },
      },
    })),
  },
};

export type SpeakingTask = 'LISTEN_AND_REPEAT' | 'TAKE_AN_INTERVIEW';

export interface SpeakingStubState {
  creates: number;
  recordings: string[];
  uploads: number;
  completions: number;
  attachments: { itemId: string; recordingId: string }[];
  submits: number;
  interviewSessions: number;
  /** Every uploaded file as the browser recorded it from the fake microphone. */
  wavs: { sampleRate: number; channels: number; bitsPerSample: number; rms: number }[];
}

export async function stubSpeaking(page: Page, task: SpeakingTask = 'LISTEN_AND_REPEAT'): Promise<SpeakingStubState> {
  const interview = task === 'TAKE_AN_INTERVIEW';
  const set = interview ? INTERVIEW_SET : LISTEN_AND_REPEAT_SET;
  const itemIds: readonly string[] = interview ? INTERVIEW_ITEM_IDS : ITEM_IDS;
  const spoken = interview ? ANSWERS : SENTENCES;
  const state: SpeakingStubState = {
    creates: 0,
    recordings: [],
    uploads: 0,
    completions: 0,
    attachments: [],
    submits: 0,
    interviewSessions: 0,
    wavs: [],
  };
  let aggregate = 1;
  let versionStatus = 'DRAFT';
  let evaluation: Json | null = null;

  const settleEvaluation = () => {
    if (versionStatus !== 'EVALUATING') return;
    versionStatus = 'EVALUATED';
    evaluation = {
      id: '51000000-0000-4000-8000-000000000900',
      versionNo: 1,
      evaluator: 'AI',
      tutorId: null,
      rubricId: interview ? 'speaking.interview' : 'speaking.repeat.rules',
      finalScore: 4,
      overallScore: 4,
      criteria: interview
        ? [
            { criterion: 'delivery', level: 4, note: 'Steady pace with short pauses.' },
            { criterion: 'languageUse', level: 4, note: 'Good range with small slips.' },
            { criterion: 'topicDevelopment', level: 3, note: 'Add one concrete example.' },
          ]
        : [
            { criterion: 'accuracy', level: 4, note: 'Most content words matched.' },
            { criterion: 'pronunciation', level: 4, note: 'Clear enough overall.' },
          ],
      strengths: interview ? ['Answers stay on the question.'] : ['Clear repetition of the reference.'],
      priorities: interview
        ? ['Support each opinion with one concrete example.']
        : ['Match every content word of the reference sentence.'],
      annotations: [],
      agreement: 'AGREED',
      needsHumanReview: false,
      capsApplied: [],
      integrityFlags: [],
      degraded: false,
      createdAt: '2026-12-01T10:06:00Z',
    };
    aggregate += 1;
  };

  const submission = () => {
    return {
      id: SUBMISSION_ID,
      userId: 'u1',
      itemSetId: set.id,
      itemSetVersion: 1,
      taskType: task,
      mode: 'PRACTICE',
      weekTaskId: null,
      examSessionId: null,
      status: versionStatus === 'DRAFT' ? 'DRAFT' : versionStatus,
      currentVersionNo: 1,
      version: aggregate,
      createdAt: '2026-12-01T10:00:00Z',
      timeLimitSeconds: 180,
      versions: [
        {
          versionNo: 1,
          status: versionStatus,
          text: '',
          wordCount: 0,
          activeSeconds: 0,
          overtimeSeconds: 0,
          submittedAt: versionStatus === 'DRAFT' ? null : new Date().toISOString(),
          countsForEstimate: true,
          evaluation,
          tutorEvaluation: null,
          effectiveScore: evaluation ? (evaluation.finalScore as number) : null,
          scoreDelta: null,
        },
      ],
      deferred: null,
    };
  };

  await page.route(`${API}/**`, async (route: Route) => {
    const request = route.request();
    const url = new URL(request.url());
    const path = url.pathname;
    const method = request.method();
    const cors = {
      'access-control-allow-origin': request.headers()['origin'] ?? '*',
      'access-control-allow-credentials': 'true',
      'access-control-allow-headers': '*',
      'access-control-allow-methods': '*',
      'access-control-expose-headers': 'ETag',
    };
    const json = (body: unknown, status = 200, headers: Record<string, string> = {}) =>
      route.fulfill({
        status,
        contentType: status >= 400 ? 'application/problem+json' : 'application/json',
        body: JSON.stringify(body),
        headers: { ...cors, ...headers },
      });

    if (method === 'OPTIONS') return json({});
    if (path === '/auth/session') {
      return json({ authenticated: true, user: { id: 'u1', roles: ['STUDENT'], emailVerified: true }, csrfToken: 't' });
    }
    if (path === '/api/v1/me') {
      return json({
        id: 'u1',
        email: 'speaking@toefly.test',
        displayName: 'Speaking Learner',
        roles: ['STUDENT'],
        onboardingStatus: 'COMPLETED',
        createdAt: '2026-12-01T09:00:00Z',
      });
    }
    if (path === '/api/v1/me/study-goal') {
      return json({ overallTarget: 4.5, examBooked: false, examDate: null, minutesPerDay: 60, revision: 1 });
    }
    if (path === '/api/v1/me/consents') {
      return json({
        items: [
          {
            consentType: 'VOICE_RECORDINGS',
            granted: true,
            recordedAt: '2026-12-01T09:00:00Z',
            source: 'WEB',
          },
          {
            consentType: 'AI_PROCESSING',
            granted: true,
            recordedAt: '2026-12-01T09:00:00Z',
            source: 'WEB',
          },
        ],
      });
    }
    if (path === '/api/v1/band-estimates/current') {
      return json({ code: 'NOT_FOUND', status: 404, title: 'Not found', type: 'about:blank' }, 404);
    }
    if (path === '/api/v1/chat-threads') return json({ items: [], page: { hasMore: false, limit: 50 } });
    if (path === '/api/v1/attempts' && method === 'GET') {
      return json({ items: [], page: { hasMore: false, limit: 20 } });
    }
    if (path === '/api/v1/item-sets' && method === 'GET') {
      const requested = url.searchParams.get('taskType');
      const items =
        !requested || requested === task
          ? [
              {
                id: set.id,
                version: 1,
                taskType: task,
                section: 'SPEAKING',
                examFormat: 'TOEFL_2026',
                topic: set.topic,
                itemCount: set.itemCount,
                estimatedMinutes: set.estimatedMinutes,
                status: 'APPROVED',
                source: set.source,
                cefr: 'B2',
              },
            ]
          : [];
      return json({ items, page: { hasMore: false, limit: 50 } });
    }
    if (path === `/api/v1/item-sets/${set.id}`) return json(set);
    if (path === '/api/v1/interview-sessions' && method === 'POST') {
      state.interviewSessions += 1;
      return json(
        {
          sessionId: '51000000-0000-4000-8000-000000000300',
          itemSetId: INTERVIEW_SET.id,
          scenario: { text: 'A researcher is interviewing students about their study habits.', audioUrl: SILENT_WAV },
          interviewer: { name: 'Ava', voice: 'en-US-AvaMultilingualNeural' },
          questions: QUESTIONS.map((question, index) => ({
            ordinal: index + 1,
            kind: question.kind,
            audioUrl: SILENT_WAV,
            responseSeconds: 1,
          })),
          timeline: { prepSec: 0, beepBeforeRecord: true, autoAdvance: true, allowReplay: false },
          submissionId: null,
          createdAt: '2026-12-01T10:00:00Z',
        },
        201,
      );
    }

    if (path === '/api/v1/submissions' && method === 'POST') {
      state.creates += 1;
      aggregate = 1;
      versionStatus = 'DRAFT';
      evaluation = null;
      return json(submission(), 201, { ETag: `"${aggregate}"` });
    }
    if (path === '/api/v1/submissions' && method === 'GET') {
      return json({ items: [], page: { hasMore: false, limit: 20 } });
    }
    if (path === `/api/v1/submissions/${SUBMISSION_ID}` && method === 'GET') {
      // After submit, every refresh (SSE or poll) completes the check, like the Writing stub.
      if (versionStatus === 'EVALUATING') settleEvaluation();
      return json(submission(), 200, { ETag: `"${aggregate}"` });
    }
    if (path.startsWith(`/api/v1/submissions/${SUBMISSION_ID}/responses/`) && method === 'PUT') {
      const itemId = path.split('/').at(-1)!;
      const body = request.postDataJSON() as { recordingId: string };
      state.attachments.push({ itemId, recordingId: body.recordingId });
      aggregate += 1;
      return json(
        {
          itemId,
          itemOrdinal: itemIds.indexOf(itemId) + 1,
          recordingId: body.recordingId,
        },
        200,
        { ETag: `"${aggregate}"` },
      );
    }
    if (path === `/api/v1/submissions/${SUBMISSION_ID}/submission` && method === 'POST') {
      state.submits += 1;
      versionStatus = 'EVALUATING';
      aggregate += 1;
      return json(submission(), 202, { ETag: `"${aggregate}"` });
    }
    if (path === `/api/v1/submissions/${SUBMISSION_ID}/events`) {
      settleEvaluation();
      const body =
        `retry: 3000\n\n` +
        `event: evaluation.status\ndata: ${JSON.stringify({ submissionId: SUBMISSION_ID, status: 'EVALUATING' })}\n\n` +
        `event: evaluation.completed\ndata: ${JSON.stringify({ submissionId: SUBMISSION_ID, versionNo: 1 })}\n\n`;
      return route.fulfill({
        status: 200,
        contentType: 'text/event-stream',
        headers: { ...cors, 'cache-control': 'no-cache' },
        body,
      });
    }

    if (path === '/api/v1/recordings' && method === 'POST') {
      const recordingId = `51000000-0000-4000-8000-${String(1000 + state.recordings.length).padStart(12, '0')}`;
      state.recordings.push(recordingId);
      return json(
        {
          recordingId,
          uploadUrl: `${API}/api/v1/__fake-upload/${recordingId}`,
          uploadHeaders: { 'Content-Type': 'audio/wav' },
          expiresAt: '2026-12-01T11:00:00Z',
        },
        201,
      );
    }
    if (path.startsWith('/api/v1/__fake-upload/') && method === 'PUT') {
      state.uploads += 1;
      const body = route.request().postDataBuffer();
      if (body) state.wavs.push(readWav(body));
      return route.fulfill({ status: 200, headers: cors, body: '' });
    }
    if (path.match(/^\/api\/v1\/recordings\/[^/]+\/upload-completion$/) && method === 'POST') {
      state.completions += 1;
      const recordingId = path.split('/')[4]!;
      return json({
        recordingId,
        status: 'UPLOADED',
        contentType: 'audio/wav',
        sizeBytes: 32044,
        durationMs: 1000,
        audioUrl: SILENT_WAV,
        audioUrlExpiresAt: '2026-12-01T11:00:00Z',
        audioDeleted: false,
        createdAt: '2026-12-01T10:00:00Z',
        expiresAt: '2027-03-01T10:00:00Z',
      });
    }
    if (path.match(/^\/api\/v1\/recordings\/[^/]+$/) && method === 'GET') {
      const recordingId = path.split('/')[4]!;
      return json({
        recordingId,
        status: 'UPLOADED',
        contentType: 'audio/wav',
        sizeBytes: 32044,
        durationMs: 1000,
        audioUrl: SILENT_WAV,
        audioUrlExpiresAt: '2026-12-01T11:00:00Z',
        audioDeleted: false,
        createdAt: '2026-12-01T10:00:00Z',
        expiresAt: '2027-03-01T10:00:00Z',
      });
    }
    if (path.endsWith('/pronunciation-assessments/latest') && method === 'GET') {
      const recordingId = path.split('/')[4]!;
      const ordinal = Math.max(
        0,
        state.attachments.findIndex((row) => row.recordingId === recordingId),
      );
      const text = spoken[ordinal] ?? spoken[0]!;
      return json({
        recordingId,
        mode: interview ? 'UNSCRIPTED' : 'SCRIPTED',
        status: 'ASSESSED',
        quotaExhausted: false,
        referenceText: interview ? null : text,
        accuracy: 82,
        fluency: 78,
        completeness: 90,
        prosody: 74,
        pronScore: 80,
        recognizedText: text,
        words: text.split(/\s+/).map((word, index) => ({
          word,
          accuracy: index === 2 ? 55 : 88,
          errorType: index === 2 ? 'Mispronunciation' : 'None',
          offsetMs: index * 120,
          durationMs: 100,
          phonemes: index === 2 ? [{ ipa: 'θ', score: 40 }] : [],
        })),
      });
    }
    if (path.endsWith('/transcriptions/latest') && method === 'GET') {
      const recordingId = path.split('/')[4]!;
      const ordinal = Math.max(
        0,
        state.attachments.findIndex((row) => row.recordingId === recordingId),
      );
      const text = spoken[ordinal] ?? spoken[0]!;
      return json({
        recordingId,
        available: true,
        text,
        words: text.split(/\s+/).map((w, index) => ({ w, startMs: index * 120, endMs: index * 120 + 100, p: 0.9 })),
        durationMs: 1000,
        language: 'en',
        provider: 'stub',
        model: 'stub',
        fallback: false,
      });
    }

    return json({ title: `not stubbed: ${method} ${path}`, status: 404, code: 'NOT_FOUND', type: 'about:blank' }, 404);
  });

  return state;
}

/** Header and loudness of a PCM WAV upload (ADR-0035: 16-bit, 16 kHz, mono). */
function readWav(body: Buffer): SpeakingStubState['wavs'][number] {
  const riff = body.toString('ascii', 0, 4) === 'RIFF' && body.toString('ascii', 8, 12) === 'WAVE';
  if (!riff) return { sampleRate: 0, channels: 0, bitsPerSample: 0, rms: 0 };
  const samples = (body.length - 44) / 2;
  let sum = 0;
  for (let i = 0; i < samples; i += 1) {
    const value = body.readInt16LE(44 + i * 2) / 32768;
    sum += value * value;
  }
  return {
    channels: body.readUInt16LE(22),
    sampleRate: body.readUInt32LE(24),
    bitsPerSample: body.readUInt16LE(34),
    rms: samples > 0 ? Math.sqrt(sum / samples) : 0,
  };
}
