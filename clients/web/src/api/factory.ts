import { infiniteQueryOptions, queryOptions, useMutation, useQueryClient } from '@tanstack/react-query';
import type { AdminGenerationRequest, GenerationJobStatus, TaskType } from './generated/contentfactory';
import { api } from './client';

const PAGE = 20;

/** Generation jobs of content-factory, newest first (docs/05 §6.3). */
export function generationJobsQuery(status?: GenerationJobStatus, taskType?: TaskType) {
  return infiniteQueryOptions({
    queryKey: ['admin', 'generation-jobs', status ?? 'ALL', taskType ?? 'ALL'],
    initialPageParam: undefined as string | undefined,
    queryFn: ({ pageParam }) => api.generation.listGenerationJobs({ status, taskType, cursor: pageParam, limit: PAGE }),
    getNextPageParam: (last) => last.nextCursor ?? undefined,
    // A running job moves stage by stage; the list follows it while the tab is open.
    refetchInterval: 5_000,
  });
}

export const generationJobQuery = (jobId: string) =>
  queryOptions({
    queryKey: ['admin', 'generation-job', jobId],
    queryFn: () => api.generation.getGenerationJob({ jobId }),
    refetchInterval: 5_000,
  });

export const validationReportQuery = (reportId: string) =>
  queryOptions({
    queryKey: ['admin', 'validation-report', reportId],
    queryFn: () => api.generation.getValidationReport({ reportId }),
    staleTime: Infinity,
  });

export function useRequestGeneration() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: ({ key, request }: { key: string; request: AdminGenerationRequest }) =>
      api.generation.requestGeneration({ idempotencyKey: key, adminGenerationRequest: request }),
    onSuccess: () => client.invalidateQueries({ queryKey: ['admin', 'generation-jobs'] }),
  });
}

export function useRetryGenerationJob() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (jobId: string) => api.generation.retryGenerationJob({ jobId }),
    onSuccess: () => client.invalidateQueries({ queryKey: ['admin'] }),
  });
}
