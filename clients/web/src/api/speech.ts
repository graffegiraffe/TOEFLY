import { queryOptions } from '@tanstack/react-query';
import {
  CreateRecordingRequestContentTypeEnum,
  CreateRecordingRequestPurposeEnum,
  ResponseError,
  type PronunciationResult,
  type Recording,
  type Transcription,
} from './generated/speech';
import { api } from './client';
import { newKey } from './practice';

/**
 * speech-service recordings (docs/05 §6.6, ADR-0035): create → presigned PUT → upload-completion.
 */

export async function uploadSpeakingRecording(blob: Blob, durationMs: number): Promise<Recording> {
  const ticket = await api.recordings.createRecording({
    idempotencyKey: newKey(),
    createRecordingRequest: {
      contentType: CreateRecordingRequestContentTypeEnum.AudioWav,
      sizeBytes: blob.size,
      durationMs: Math.max(1, Math.round(durationMs)),
      purpose: CreateRecordingRequestPurposeEnum.SpeakingResponse,
    },
  });
  const headers = new Headers(ticket.uploadHeaders ?? {});
  if (!headers.has('Content-Type')) headers.set('Content-Type', 'audio/wav');
  const put = await fetch(ticket.uploadUrl, { method: 'PUT', headers, body: blob });
  if (!put.ok) {
    throw new Error(`UPLOAD_FAILED:${put.status}`);
  }
  return api.recordings.completeRecordingUpload({ recordingId: ticket.recordingId });
}

export async function uploadWithRetries(blob: Blob, durationMs: number, attempts = 3): Promise<Recording> {
  let last: unknown;
  for (let i = 0; i < attempts; i += 1) {
    try {
      return await uploadSpeakingRecording(blob, durationMs);
    } catch (error) {
      last = error;
      await new Promise((resolve) => setTimeout(resolve, 400 * 2 ** i));
    }
  }
  throw last instanceof Error ? last : new Error('UPLOAD_FAILED');
}

export const recordingQuery = (recordingId: string) =>
  queryOptions({
    queryKey: ['speech', 'recording', recordingId],
    queryFn: () => api.recordings.getRecording({ recordingId }),
    staleTime: 5 * 60_000,
    retry: false,
  });

export const pronunciationQuery = (recordingId: string) =>
  queryOptions({
    queryKey: ['speech', 'pronunciation', recordingId],
    queryFn: async (): Promise<PronunciationResult | null> => {
      try {
        return await api.recordings.getLatestPronunciationAssessment({ recordingId });
      } catch (error) {
        if (error instanceof ResponseError && error.response.status === 404) return null;
        throw error;
      }
    },
    retry: false,
  });

export const transcriptionQuery = (recordingId: string) =>
  queryOptions({
    queryKey: ['speech', 'transcription', recordingId],
    queryFn: async (): Promise<Transcription | null> => {
      try {
        return await api.recordings.getLatestTranscription({ recordingId });
      } catch (error) {
        if (error instanceof ResponseError && error.response.status === 404) return null;
        throw error;
      }
    },
    retry: false,
  });
