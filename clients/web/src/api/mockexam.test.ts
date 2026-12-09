import { beforeEach, describe, expect, it, vi } from 'vitest';
import { examAnswerTransport } from './mockexam';

const recordExamModuleAnswer = vi.fn();
vi.mock('@/api/client', () => ({
  api: {
    examSessions: {
      recordExamModuleAnswer: (...a: unknown[]) => recordExamModuleAnswer(...a),
    },
  },
}));

describe('exam answer transport', () => {
  beforeEach(() => recordExamModuleAnswer.mockReset());

  it('sends a choice as a JSON array, as practice-service expects', async () => {
    recordExamModuleAnswer.mockResolvedValue({ itemId: 'i1', answered: true });
    const transport = examAnswerTransport('s1', 'm1', {}, () => {});

    const version = await transport.save('i1', { type: 'CHOICE', optionIds: ['B'] }, 0);

    expect(version).toBe(1);
    const request = recordExamModuleAnswer.mock.calls[0]?.[0];
    expect(request).toMatchObject({ sessionId: 's1', moduleId: 'm1', itemId: 'i1' });
    expect(JSON.parse(JSON.stringify(request.examAnswerRequest.answer))).toEqual({ type: 'CHOICE', optionIds: ['B'] });
  });
});
