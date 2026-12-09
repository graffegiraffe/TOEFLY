import {
  createMemoryHistory,
  createRootRoute,
  createRoute,
  createRouter,
  RouterProvider,
} from '@tanstack/react-router';
import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import '@/i18n';
import { Provenance, type WeekTask } from '@/api/generated/planning';
import { TaskRow } from './task-row';

function renderRow(task: WeekTask) {
  const root = createRootRoute({ component: () => <TaskRow task={task} weekNo={1} /> });
  const router = createRouter({
    routeTree: root.addChildren([createRoute({ getParentRoute: () => root, path: '/tasks/$weekTaskId' })]),
    history: createMemoryHistory({ initialEntries: ['/'] }),
  });
  return render(<RouterProvider router={router} />);
}

const task = (over: Partial<WeekTask> = {}) =>
  ({
    taskId: 't1',
    weekId: 'w1',
    kind: 'ITEM_SET',
    section: 'LISTENING',
    dayIndex: 2,
    ordinal: 1,
    status: 'PENDING',
    estimatedMinutes: 7,
    title: 'Academic talk: Why some birds sing at dawn',
    taskType: 'LISTEN_ACADEMIC_TALK',
    itemSetId: 's1',
    provenance: 'EXTRACTED',
    legacy: false,
    ...over,
  }) as WeekTask;

describe('TaskRow provenance (AC-04.02.2, docs/12 stage 9 decision 13)', () => {
  it('marks a set Toefly Tutor wrote as AI-generated', async () => {
    renderRow(task({ provenance: Provenance.Generated }));
    expect(await screen.findByTestId('task-generated')).toHaveTextContent('AI-generated');
  });

  it('leaves book sets without the mark', async () => {
    renderRow(task());
    expect(await screen.findByText('Academic talk: Why some birds sing at dawn')).toBeInTheDocument();
    expect(screen.queryByTestId('task-generated')).not.toBeInTheDocument();
  });
});
