import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { fireEvent, render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import '@/i18n';
import { GenerationJobStatus, GenerationOrigin, GenerationPriority, TaskType } from '@/api/generated/contentfactory';

const listJobs = vi.fn();
const requestGeneration = vi.fn();
const retry = vi.fn();
vi.mock('@/api/client', () => ({
  api: {
    generation: {
      listGenerationJobs: (...a: unknown[]) => listJobs(...a),
      requestGeneration: (...a: unknown[]) => requestGeneration(...a),
      retryGenerationJob: (...a: unknown[]) => retry(...a),
      getGenerationJob: vi.fn(),
      getValidationReport: vi.fn(),
    },
    contentAdmin: { adminGetItemSet: vi.fn() },
  },
}));

import { GenerationNotes } from './generation-notes';
import { GenerationPanel } from './generation-panel';

function renderWithClient(ui: React.ReactNode) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(<QueryClientProvider client={client}>{ui}</QueryClientProvider>);
}

const job = (over: Record<string, unknown> = {}) => ({
  jobId: 'j1',
  requestId: 'r1',
  origin: GenerationOrigin.Planning,
  priority: GenerationPriority.Urgent,
  taskType: TaskType.ListenAcademicTalk,
  count: 2,
  published: 1,
  status: GenerationJobStatus.Partial,
  targetCefr: 'B2',
  targetB: 0.5,
  topicArea: 'Biology',
  requestedBy: 'planning-service',
  lastError: 'This task has exactly 4 questions.',
  createdAt: new Date('2026-12-09T10:00:00Z'),
  updatedAt: new Date('2026-12-09T10:05:00Z'),
  ...over,
});

describe('Generation tab (docs/12 stage 9, decision 14)', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    listJobs.mockResolvedValue({ items: [job()], nextCursor: null });
    requestGeneration.mockResolvedValue(job({ status: GenerationJobStatus.Accepted }));
    retry.mockResolvedValue(job({ status: GenerationJobStatus.Accepted }));
  });

  it('lists jobs with their stage as text and the published count', async () => {
    renderWithClient(<GenerationPanel />);
    const table = await screen.findByRole('table');
    const row = (await within(table).findByText('Listen academic talk')).closest('tr')!;
    expect(within(row).getByText('Partial')).toBeInTheDocument();
    expect(within(row).getByText('1 of 2 published')).toBeInTheDocument();
    expect(within(row).getByText('This task has exactly 4 questions.')).toBeInTheDocument();
  });

  it('a partial job offers Retry for its failed sets', async () => {
    renderWithClient(<GenerationPanel />);
    await userEvent.click(await screen.findByRole('button', { name: 'Retry' }));
    expect(retry).toHaveBeenCalledWith({ jobId: 'j1' });
  });

  it('a running job shows its stage and no Retry', async () => {
    listJobs.mockResolvedValue({ items: [job({ status: GenerationJobStatus.Solving })], nextCursor: null });
    renderWithClient(<GenerationPanel />);
    expect(await screen.findByText('In progress: Solving')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Retry' })).not.toBeInTheDocument();
  });

  it('a manual request sends the type, the count and a fresh Idempotency-Key', async () => {
    renderWithClient(<GenerationPanel />);
    await userEvent.selectOptions(screen.getByLabelText('Task type'), TaskType.ReadDailyLife);
    fireEvent.change(screen.getByLabelText('Sets'), { target: { value: '3' } });
    await userEvent.type(screen.getByLabelText('Topic area'), 'Campus life');
    await userEvent.click(screen.getByRole('button', { name: 'Generate' }));

    expect(requestGeneration).toHaveBeenCalledWith({
      idempotencyKey: expect.stringMatching(/^[0-9a-f-]{36}$/),
      adminGenerationRequest: {
        taskType: TaskType.ReadDailyLife,
        count: 3,
        targetCefr: null,
        topicArea: 'Campus life',
        priority: GenerationPriority.Urgent,
      },
    });
    expect(await screen.findByText('The job is in the queue. It appears in the list below.')).toBeInTheDocument();
  });

  it('the generation block says why a set waits for review', () => {
    render(
      <GenerationNotes
        generation={{
          promptVersion: 'factory.generate.READ_DAILY_LIFE@1',
          model: 'openai/gpt-oss-120b',
          trust: 'CANARY',
          solver: { agreement: 'PASS', agreementShare: 1 },
          similarity: { maxCosine: null, maxNgramOverlap: 0, longestCommonRunWords: 3 },
          difficulty: { bTarget: 0.5, bText: 0.62, cefrEstimate: 'B2' },
          reasons: ['trust: new prompt version (CANARY)'],
        }}
      />,
    );
    expect(screen.getByText('factory.generate.READ_DAILY_LIFE@1')).toBeInTheDocument();
    expect(screen.getByText('PASS · 100%')).toBeInTheDocument();
    expect(screen.getByText('trust: new prompt version (CANARY)')).toBeInTheDocument();
  });
});
