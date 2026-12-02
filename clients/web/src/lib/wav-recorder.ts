/**
 * WAV PCM 16-bit 16 kHz mono recording via AudioWorklet (ADR-0035, docs/07-ux-ui.md §3.8).
 * Falls back to a ScriptProcessorNode path only when the worklet module fails after support checks.
 */

export const TARGET_RATE = 16_000;
export const BEEP_HZ = 880;
export const BEEP_MS = 300;

const WORKLET_NAME = 'toefly-pcm-capture';

const WORKLET_SOURCE = `
class ToeflyPcmCapture extends AudioWorkletProcessor {
  process(inputs) {
    const channel = inputs[0] && inputs[0][0];
    if (channel && channel.length) {
      this.port.postMessage(channel);
    }
    return true;
  }
}
registerProcessor('${WORKLET_NAME}', ToeflyPcmCapture);
`;

export function supportsSpeakingRecording(): boolean {
  return (
    typeof window !== 'undefined' &&
    typeof navigator !== 'undefined' &&
    typeof navigator.mediaDevices?.getUserMedia === 'function' &&
    typeof window.AudioContext === 'function' &&
    typeof window.AudioWorkletNode === 'function'
  );
}

function downsample(input: Float32Array, inputRate: number, outputRate: number): Float32Array {
  if (inputRate === outputRate) return input;
  const ratio = inputRate / outputRate;
  const length = Math.max(1, Math.floor(input.length / ratio));
  const output = new Float32Array(length);
  for (let i = 0; i < length; i += 1) {
    const start = Math.floor(i * ratio);
    const end = Math.min(input.length, Math.floor((i + 1) * ratio));
    let sum = 0;
    let count = 0;
    for (let j = start; j < end; j += 1) {
      sum += input[j]!;
      count += 1;
    }
    output[i] = count > 0 ? sum / count : (input[start] ?? 0);
  }
  return output;
}

function encodeWav(samples: Float32Array, sampleRate: number): Blob {
  const dataSize = samples.length * 2;
  const buffer = new ArrayBuffer(44 + dataSize);
  const view = new DataView(buffer);
  const writeString = (offset: number, text: string) => {
    for (let i = 0; i < text.length; i += 1) view.setUint8(offset + i, text.charCodeAt(i));
  };
  writeString(0, 'RIFF');
  view.setUint32(4, 36 + dataSize, true);
  writeString(8, 'WAVE');
  writeString(12, 'fmt ');
  view.setUint32(16, 16, true);
  view.setUint16(20, 1, true);
  view.setUint16(22, 1, true);
  view.setUint32(24, sampleRate, true);
  view.setUint32(28, sampleRate * 2, true);
  view.setUint16(32, 2, true);
  view.setUint16(34, 16, true);
  writeString(36, 'data');
  view.setUint32(40, dataSize, true);
  let offset = 44;
  for (let i = 0; i < samples.length; i += 1) {
    const sample = Math.max(-1, Math.min(1, samples[i]!));
    view.setInt16(offset, sample < 0 ? sample * 0x8000 : sample * 0x7fff, true);
    offset += 2;
  }
  return new Blob([buffer], { type: 'audio/wav' });
}

export interface WavRecording {
  blob: Blob;
  durationMs: number;
  sizeBytes: number;
  /** Live RMS levels 0–1 sampled while recording (for the waveform). */
  levels: number[];
}

export interface RecordHandlers {
  onLevel?: (level: number) => void;
  /** Called after the beep, when PCM capture starts. */
  onCaptureStart?: () => void;
}

export interface WavRecorder {
  /** Plays the 880 Hz beep, then records until `durationMs` elapses. */
  record(durationMs: number, handlers?: RecordHandlers | ((level: number) => void)): Promise<WavRecording>;
  close(): Promise<void>;
}

async function loadWorklet(context: AudioContext): Promise<void> {
  const blob = new Blob([WORKLET_SOURCE], { type: 'application/javascript' });
  const url = URL.createObjectURL(blob);
  try {
    await context.audioWorklet.addModule(url);
  } finally {
    URL.revokeObjectURL(url);
  }
}

export async function playBeep(context: AudioContext): Promise<void> {
  const oscillator = context.createOscillator();
  const gain = context.createGain();
  oscillator.type = 'sine';
  oscillator.frequency.value = BEEP_HZ;
  gain.gain.value = 0.2;
  oscillator.connect(gain);
  gain.connect(context.destination);
  const start = context.currentTime;
  oscillator.start(start);
  gain.gain.setValueAtTime(0.2, start);
  gain.gain.exponentialRampToValueAtTime(0.001, start + BEEP_MS / 1000);
  oscillator.stop(start + BEEP_MS / 1000);
  await new Promise((resolve) => setTimeout(resolve, BEEP_MS + 20));
}

declare global {
  interface Window {
    /** Playwright / vitest hook: skip the real mic and return a silent WAV (ADR-0035 still encoded). */
    __toeflyCreateWavRecorder?: () => Promise<WavRecorder>;
  }
}

/** Builds a silent WAV of the given duration (used by the e2e fake recorder). */
export function silentWav(durationMs: number): WavRecording {
  const samples = Math.max(1, Math.round((durationMs / 1000) * TARGET_RATE));
  const pcm = new Float32Array(samples);
  const blob = encodeWav(pcm, TARGET_RATE);
  return { blob, durationMs, sizeBytes: blob.size, levels: Array.from({ length: 32 }, () => 0.05) };
}

/** Opens the mic once and returns a recorder that reuses the stream for every sentence. */
export async function createWavRecorder(): Promise<WavRecorder> {
  if (typeof window !== 'undefined' && window.__toeflyCreateWavRecorder) {
    return window.__toeflyCreateWavRecorder();
  }
  if (!supportsSpeakingRecording()) {
    throw new Error('UNSUPPORTED');
  }
  const stream = await navigator.mediaDevices.getUserMedia({
    audio: {
      channelCount: 1,
      echoCancellation: true,
      noiseSuppression: true,
      autoGainControl: true,
    },
  });
  const context = new AudioContext();
  if (context.state === 'suspended') await context.resume();
  await loadWorklet(context);
  const source = context.createMediaStreamSource(stream);
  const analyser = context.createAnalyser();
  analyser.fftSize = 256;
  source.connect(analyser);

  let closed = false;

  return {
    async record(durationMs, handlers) {
      if (closed) throw new Error('CLOSED');
      const onLevel = typeof handlers === 'function' ? handlers : handlers?.onLevel;
      const onCaptureStart = typeof handlers === 'function' ? undefined : handlers?.onCaptureStart;
      await playBeep(context);
      onCaptureStart?.();
      const chunks: Float32Array[] = [];
      const levels: number[] = [];
      const node = new AudioWorkletNode(context, WORKLET_NAME);
      const inputRate = context.sampleRate;
      node.port.onmessage = (event: MessageEvent<Float32Array>) => {
        const frame = event.data;
        if (!(frame instanceof Float32Array) || frame.length === 0) return;
        chunks.push(new Float32Array(frame));
        let sum = 0;
        for (let i = 0; i < frame.length; i += 1) sum += frame[i]! * frame[i]!;
        const rms = Math.sqrt(sum / frame.length);
        levels.push(Math.min(1, rms * 4));
        onLevel?.(levels[levels.length - 1]!);
      };
      source.connect(node);
      await new Promise((resolve) => setTimeout(resolve, durationMs));
      source.disconnect(node);
      node.port.onmessage = null;
      node.disconnect();

      const total = chunks.reduce((sum, chunk) => sum + chunk.length, 0);
      const merged = new Float32Array(total);
      let offset = 0;
      for (const chunk of chunks) {
        merged.set(chunk, offset);
        offset += chunk.length;
      }
      const pcm = downsample(merged, inputRate, TARGET_RATE);
      const blob = encodeWav(pcm, TARGET_RATE);
      return {
        blob,
        durationMs: Math.round((pcm.length / TARGET_RATE) * 1000),
        sizeBytes: blob.size,
        levels,
      };
    },
    async close() {
      if (closed) return;
      closed = true;
      source.disconnect();
      analyser.disconnect();
      stream.getTracks().forEach((track) => track.stop());
      await context.close();
    },
  };
}

/** Three-second mic check: record, then return a blob URL for playback. */
export async function micCheck(seconds = 3): Promise<{ blob: Blob; url: string }> {
  const recorder = await createWavRecorder();
  try {
    const recording = await recorder.record(seconds * 1000);
    return { blob: recording.blob, url: URL.createObjectURL(recording.blob) };
  } finally {
    await recorder.close();
  }
}
