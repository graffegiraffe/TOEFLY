import type { Page, Route } from '@playwright/test';
import { API } from './practice-stub';

/**
 * Assessment + speech stubs for Listen and Repeat (docs/05 §6.5–6.6). Short response windows and a fake
 * WAV recorder keep the Playwright run under a minute without a real microphone.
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

export interface SpeakingStubState {
  creates: number;
  recordings: string[];
  uploads: number;
  completions: number;
  attachments: { itemId: string; recordingId: string }[];
  submits: number;
}

export async function stubSpeaking(page: Page): Promise<SpeakingStubState> {
  const state: SpeakingStubState = {
    creates: 0,
    recordings: [],
    uploads: 0,
    completions: 0,
    attachments: [],
    submits: 0,
  };
  let aggregate = 1;
  let versionStatus = 'DRAFT';
  let evaluation: Json | null = null;

  await page.addInitScript(() => {
    window.__toeflyCreateWavRecorder = async () => ({
      async record(durationMs: number, handlers?: { onCaptureStart?: () => void; onLevel?: (n: number) => void }) {
        await new Promise((resolve) => setTimeout(resolve, 30));
        handlers?.onCaptureStart?.();
        const steps = Math.max(1, Math.round(durationMs / 100));
        for (let i = 0; i < steps; i += 1) {
          handlers?.onLevel?.(0.2 + (i % 5) * 0.1);
          await new Promise((resolve) => setTimeout(resolve, 100));
        }
        const samples = Math.max(1, Math.round((durationMs / 1000) * 16_000));
        const buffer = new ArrayBuffer(44 + samples * 2);
        const view = new DataView(buffer);
        const write = (offset: number, text: string) => {
          for (let i = 0; i < text.length; i += 1) view.setUint8(offset + i, text.charCodeAt(i));
        };
        write(0, 'RIFF');
        view.setUint32(4, 36 + samples * 2, true);
        write(8, 'WAVE');
        write(12, 'fmt ');
        view.setUint32(16, 16, true);
        view.setUint16(20, 1, true);
        view.setUint16(22, 1, true);
        view.setUint32(24, 16_000, true);
        view.setUint32(28, 32_000, true);
        view.setUint16(32, 2, true);
        view.setUint16(34, 16, true);
        write(36, 'data');
        view.setUint32(40, samples * 2, true);
        return {
          blob: new Blob([buffer], { type: 'audio/wav' }),
          durationMs,
          sizeBytes: 44 + samples * 2,
          levels: Array.from({ length: 32 }, (_, i) => 0.15 + (i % 4) * 0.05),
        };
      },
      async close() {},
    });
  });

  const settleEvaluation = () => {
    if (versionStatus !== 'EVALUATING') return;
    versionStatus = 'EVALUATED';
    evaluation = {
      id: '51000000-0000-4000-8000-000000000900',
      versionNo: 1,
      evaluator: 'AI',
      tutorId: null,
      rubricId: 'speaking.repeat.rules',
      finalScore: 4,
      overallScore: 4,
      criteria: [
        { criterion: 'accuracy', level: 4, note: 'Most content words matched.' },
        { criterion: 'pronunciation', level: 4, note: 'Clear enough overall.' },
      ],
      strengths: ['Clear repetition of the reference.'],
      priorities: ['Match every content word of the reference sentence.'],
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
      itemSetId: LISTEN_AND_REPEAT_SET.id,
      itemSetVersion: 1,
      taskType: 'LISTEN_AND_REPEAT',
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
        !requested || requested === 'LISTEN_AND_REPEAT'
          ? [
              {
                id: LISTEN_AND_REPEAT_SET.id,
                version: 1,
                taskType: 'LISTEN_AND_REPEAT',
                section: 'SPEAKING',
                examFormat: 'TOEFL_2026',
                topic: LISTEN_AND_REPEAT_SET.topic,
                itemCount: 7,
                estimatedMinutes: 3,
                status: 'APPROVED',
                source: LISTEN_AND_REPEAT_SET.source,
                cefr: 'B2',
              },
            ]
          : [];
      return json({ items, page: { hasMore: false, limit: 50 } });
    }
    if (path === `/api/v1/item-sets/${LISTEN_AND_REPEAT_SET.id}`) return json(LISTEN_AND_REPEAT_SET);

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
          itemOrdinal: ITEM_IDS.indexOf(itemId as (typeof ITEM_IDS)[number]) + 1,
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
      const text = SENTENCES[ordinal] ?? SENTENCES[0]!;
      return json({
        recordingId,
        mode: 'SCRIPTED',
        status: 'ASSESSED',
        quotaExhausted: false,
        referenceText: text,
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
      const text = SENTENCES[ordinal] ?? SENTENCES[0]!;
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
