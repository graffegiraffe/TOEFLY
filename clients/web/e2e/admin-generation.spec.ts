import { expect, test, type Page } from '@playwright/test';
import { expectNoSeriousViolations } from './flows';

// The Generation tab against a stubbed API: the jobs, the validation report of an attempt, a manual request, a
// retry, and the review of a generated set in Item sets (docs/12 stage 9, decision 14). The pipeline itself is
// covered by the component tests of content-factory and content-service.
const API = 'http://api.toefly.localhost:8080';

const job = {
  jobId: 'j1',
  requestId: 'r1',
  origin: 'PLANNING',
  priority: 'URGENT',
  taskType: 'LISTEN_ACADEMIC_TALK',
  count: 2,
  published: 1,
  status: 'PARTIAL',
  targetCefr: 'B2',
  targetB: 0.5,
  topicArea: 'Biology',
  requestedBy: 'planning-service',
  lastError: 'This task has exactly 4 questions.',
  createdAt: '2026-12-09T10:00:00Z',
  updatedAt: '2026-12-09T10:05:00Z',
  finishedAt: '2026-12-09T10:05:00Z',
};

const detail = {
  ...job,
  promptVersion: 'factory.generate.LISTEN_ACADEMIC_TALK@1',
  modelId: 'openai/gpt-oss-120b',
  nextRunAt: '2026-12-09T10:05:00Z',
  slots: [
    {
      slot: 1,
      status: 'PUBLISHED',
      attempts: 2,
      itemSetId: 'g1',
      reportId: 'rep1',
      topic: 'Why some birds sing at dawn',
    },
    {
      slot: 2,
      status: 'FAILED',
      attempts: 3,
      reportId: 'rep2',
      topic: null,
      feedback: 'This task has exactly 4 questions.',
    },
  ],
};

const report = {
  reportId: 'rep1',
  jobId: 'j1',
  slot: 1,
  attempt: 2,
  verdict: 'WARN',
  recommendedStatus: 'IN_REVIEW',
  solverAgreement: 1,
  difficultyB: 0.62,
  difficultyBasis: 'TEXT_METRICS',
  model: 'openai/gpt-oss-120b',
  stages: [
    { stage: 'PLANNING', passed: true, details: { seed: 91823 } },
    { stage: 'GENERATING', passed: true, details: {} },
    {
      stage: 'RULE_CHECK',
      passed: true,
      details: {
        schema: [],
        violations: [
          { code: 'profile.fkgl', severity: 'WARN', detail: 'fkgl 7.73 is outside 8.25–15.25 of real sets.' },
        ],
      },
    },
    { stage: 'DEDUP', passed: true, details: { maxCosine: 0.41 } },
    {
      stage: 'SOLVING',
      passed: true,
      details: {
        items: [
          {
            itemOrdinal: 1,
            answer: 'Possible reasons that birds sing before sunrise',
            confidence: 0.93,
            verdict: 'PASS',
            agreed: true,
          },
        ],
      },
    },
    { stage: 'VALIDATING', passed: true, details: { verdict: 'PASS' } },
    {
      stage: 'PUBLISHING',
      passed: true,
      details: { reasons: ['audio: not synthesised and checked yet', 'trust: new prompt version (CANARY)'] },
    },
  ],
  draft: { topic: 'Why some birds sing at dawn' },
  payload: { stimulus: { contextLine: 'Listen to part of a talk in a biology class.' }, items: [] },
  createdAt: '2026-12-09T10:04:00Z',
};

const generatedSet = {
  id: 'g1',
  version: 1,
  taskType: 'LISTEN_ACADEMIC_TALK',
  section: 'LISTENING',
  examFormat: 'TOEFL_2026',
  cefr: 'B2',
  topic: 'Why some birds sing at dawn',
  skills: ['listening.main_idea'],
  itemCount: 4,
  estimatedMinutes: 3.5,
  status: 'IN_REVIEW',
  provenance: 'GENERATED',
  source: { code: 'generated', title: 'Generated for TOEFLY', attribution: 'Generated for TOEFLY', legacy: false },
  payload: { stimulus: { contextLine: 'Listen to part of a talk in a biology class.' }, items: [] },
  generation: {
    promptVersion: 'factory.generate.LISTEN_ACADEMIC_TALK@1',
    model: 'openai/gpt-oss-120b',
    trust: 'CANARY',
    solver: { agreement: 'PASS', agreementShare: 1 },
    similarity: { maxCosine: 0.41, maxNgramOverlap: 0, longestCommonRunWords: 3 },
    difficulty: { bTarget: 0.5, bText: 0.62, cefrEstimate: 'B2' },
    reasons: ['audio: not synthesised and checked yet', 'trust: new prompt version (CANARY)'],
  },
};

async function stubApi(page: Page) {
  const calls = { requests: [] as unknown[], retries: [] as string[], patches: [] as unknown[] };
  await page.route(`${API}/**`, async (route) => {
    const url = new URL(route.request().url());
    const method = route.request().method();
    const json = (body: unknown, status = 200) =>
      route.fulfill({
        status,
        contentType: 'application/json',
        body: JSON.stringify(body),
        headers: {
          'access-control-allow-origin': route.request().headers()['origin'] ?? '*',
          'access-control-allow-credentials': 'true',
          'access-control-allow-headers': '*',
          'access-control-allow-methods': '*',
        },
      });
    if (method === 'OPTIONS') return json({});
    if (url.pathname === '/auth/session') {
      return json({ authenticated: true, user: { id: 'u1', roles: ['ADMIN'], emailVerified: true }, csrfToken: 't' });
    }
    if (url.pathname === '/api/v1/me') {
      return json({
        id: 'u1',
        email: 'admin@toefly.test',
        displayName: 'Ada Admin',
        roles: ['ADMIN'],
        onboardingStatus: 'COMPLETED',
        createdAt: '2026-11-01T10:00:00Z',
      });
    }
    if (url.pathname === '/api/v1/sources') return json({ items: [generatedSet.source] });
    if (url.pathname === '/api/v1/admin/item-sets' && method === 'GET') {
      return json({
        items: [{ ...generatedSet, sourceCode: 'generated', openReports: 0 }],
        page: { hasMore: false },
      });
    }
    if (url.pathname === '/api/v1/admin/item-sets/g1' && method === 'GET') return json(generatedSet);
    if (url.pathname === '/api/v1/admin/item-sets/g1' && method === 'PATCH') {
      calls.patches.push(route.request().postDataJSON());
      return json({ ...generatedSet, status: 'APPROVED', sourceCode: 'generated', openReports: 0 });
    }
    if (url.pathname === '/api/v1/admin/generation-jobs') return json({ items: [job], nextCursor: null });
    if (url.pathname === '/api/v1/admin/generation-jobs/j1') return json(detail);
    if (url.pathname === '/api/v1/admin/generation-jobs/j1/retry') {
      calls.retries.push('j1');
      return json({ ...detail, status: 'ACCEPTED' }, 202);
    }
    if (url.pathname === '/api/v1/admin/validation-reports/rep1') return json(report);
    if (url.pathname === '/api/v1/admin/generation-requests' && method === 'POST') {
      calls.requests.push({ key: route.request().headers()['idempotency-key'], body: route.request().postDataJSON() });
      return json({ ...detail, jobId: 'j2', status: 'ACCEPTED', slots: [] }, 202);
    }
    return json({ code: 'NOT_FOUND' }, 404);
  });
  return calls;
}

test.describe('docs/12 stage 9: generation jobs in the content administration', () => {
  test('an administrator reads a job and its validation report, retries it and asks for new sets', async ({ page }) => {
    const calls = await stubApi(page);
    await page.goto('/admin/content');
    await page.getByRole('tab', { name: 'Generation' }).click();

    const table = page.getByRole('table');
    await expect(table.getByText('Listen academic talk')).toBeVisible();
    await expect(table.getByText('1 of 2 published')).toBeVisible();
    await expectNoSeriousViolations(page);

    await table.getByRole('button', { name: 'View' }).click();
    const jobDialog = page.getByRole('dialog', { name: 'Generation of Listen academic talk' });
    await expect(jobDialog.getByText('Why some birds sing at dawn')).toBeVisible();
    await expect(jobDialog.getByText('Problems of the last attempt: This task has exactly 4 questions.')).toBeVisible();
    await expectNoSeriousViolations(page);
    await jobDialog.getByRole('button', { name: 'Validation report' }).first().click();

    const reportDialog = page.getByRole('dialog', { name: 'Set 1, attempt 2' });
    await expect(reportDialog.getByText('Passed, waits for review')).toBeVisible();
    await expect(reportDialog.getByText('trust: new prompt version (CANARY)')).toBeVisible();
    await expect(reportDialog.getByText('fkgl 7.73 is outside 8.25–15.25 of real sets.')).toBeVisible();
    await expectNoSeriousViolations(page);
    await reportDialog.getByRole('button', { name: 'Close' }).click();

    await table.getByRole('button', { name: 'Retry' }).click();
    await expect.poll(() => calls.retries).toEqual(['j1']);

    await page.getByLabel('Task type').selectOption('READ_DAILY_LIFE');
    await page.getByLabel('Topic area').fill('Campus life');
    await page.getByRole('button', { name: 'Generate' }).click();
    await expect(page.getByText('The job is in the queue. It appears in the list below.')).toBeVisible();
    await expect.poll(() => calls.requests.length).toBe(1);
    expect(calls.requests[0]).toMatchObject({
      key: expect.stringMatching(/^[0-9a-f-]{36}$/),
      body: { taskType: 'READ_DAILY_LIFE', count: 1, topicArea: 'Campus life', priority: 'URGENT' },
    });
  });

  test('a generated set shows its generation block in review and is approved', async ({ page }) => {
    const calls = await stubApi(page);
    await page.goto('/admin/content');
    await page.getByLabel('Origin').selectOption('GENERATED');
    await page.getByRole('button', { name: 'View' }).click();

    const dialog = page.getByRole('dialog', { name: 'Why some birds sing at dawn' });
    await expect(dialog.getByText('AI-generated')).toBeVisible();
    await expect(dialog.getByText('factory.generate.LISTEN_ACADEMIC_TALK@1')).toBeVisible();
    await expect(dialog.getByText('audio: not synthesised and checked yet')).toBeVisible();
    await expectNoSeriousViolations(page);
    await dialog.getByRole('button', { name: 'Close' }).click();

    await page.getByRole('button', { name: 'Approve' }).click();
    await expect.poll(() => calls.patches).toEqual([{ status: 'APPROVED' }]);
  });

  test('the Generation tab passes accessibility checks in the dark theme', async ({ page }) => {
    await stubApi(page);
    await page.emulateMedia({ colorScheme: 'dark' });
    await page.goto('/admin/content');
    await page.getByRole('tab', { name: 'Generation' }).click();
    await expect(page.getByRole('table').getByText('Listen academic talk')).toBeVisible();
    await expectNoSeriousViolations(page);
  });
});
