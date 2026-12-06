import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { expect, test } from '@playwright/test';
import { expectNoSeriousViolations } from './flows';
import { stubSpeaking, SUBMISSION_ID } from './speaking-stub';

// The real recorder (AudioWorklet + getUserMedia) captures Chrome's fake microphone, which plays a WAV file.
const VOICE = path.join(path.dirname(fileURLToPath(import.meta.url)), 'fixtures', 'voice.wav');
test.use({
  permissions: ['microphone'],
  launchOptions: {
    args: [
      '--use-fake-ui-for-media-stream',
      '--use-fake-device-for-media-stream',
      `--use-file-for-fake-audio-capture=${VOICE}`,
    ],
  },
});

test.describe('US-10 Speaking Listen and Repeat', () => {
  test('consent gate, auto-record without Stop, upload, review highlights', async ({ page }) => {
    const state = await stubSpeaking(page);
    await page.goto('/practice?type=LISTEN_AND_REPEAT');
    await page.getByRole('button', { name: 'Start: office kitchen' }).click();
    await expect(page).toHaveURL(new RegExp(`/speak/${SUBMISSION_ID}$`));
    expect(state.creates).toBe(1);

    await expect(page.getByTestId('speaking-prep-gate')).toBeVisible();
    await page.getByRole('button', { name: 'Test microphone' }).click();
    await expect(page.getByRole('button', { name: 'Continue' })).toBeEnabled({ timeout: 20_000 });
    await page.getByRole('button', { name: 'Continue' }).click();

    await expect(page.getByText(/welcoming new employees/i)).toBeVisible();
    await page.getByRole('button', { name: 'Start', exact: true }).click();

    // Seven 1-second windows recorded from the fake microphone; no Stop control anywhere.
    await expect(page.getByTestId('speaking-recorder')).toBeVisible();
    await expect(page.getByRole('button', { name: /stop/i })).toHaveCount(0);
    await expect(page).toHaveURL(new RegExp(`/review/submissions/${SUBMISSION_ID}`), { timeout: 90_000 });
    expect(state.attachments).toHaveLength(7);
    expect(state.completions).toBe(7);
    expect(state.submits).toBe(1);
    expect(state.wavs).toHaveLength(7);
    for (const wav of state.wavs) {
      expect(wav).toMatchObject({ sampleRate: 16_000, channels: 1, bitsPerSample: 16 });
      expect(wav.rms).toBeGreaterThan(0.01);
    }

    const review = page.getByTestId('speaking-review');
    const rubric = review.getByTestId('rubric-score');
    await expect(rubric).toBeVisible({ timeout: 15_000 });
    await expect(rubric.getByTestId('score-value')).toHaveText('4');
    await expect(rubric.getByText('Accuracy', { exact: true })).toBeVisible();
    await expect(rubric.getByText('Pronunciation', { exact: true })).toBeVisible();
    await expect(page.getByTestId('speaking-item-1')).toBeVisible();
    await expect(page.getByTestId('pronunciation-text').first()).toBeVisible();
    await expect(page.getByText(/Sounds to practice/).first()).toBeVisible();
    await expectNoSeriousViolations(page);
  });
});

test.describe('US-11 Speaking Take an Interview', () => {
  test('voice questions, four recorded answers without Stop, review with the interview rubric', async ({ page }) => {
    const state = await stubSpeaking(page, 'TAKE_AN_INTERVIEW');
    await page.goto('/practice?type=TAKE_AN_INTERVIEW');
    await page.getByRole('button', { name: 'Start: study habits' }).click();
    await expect(page).toHaveURL(new RegExp(`/speak/${SUBMISSION_ID}$`));
    expect(state.creates).toBe(1);
    await expect.poll(() => state.interviewSessions).toBe(1);

    await page.getByRole('button', { name: 'Test microphone' }).click();
    await expect(page.getByRole('button', { name: 'Continue' })).toBeEnabled({ timeout: 20_000 });
    await page.getByRole('button', { name: 'Continue' }).click();
    await page.getByRole('button', { name: 'Start', exact: true }).click();

    // The interviewer's questions are audio only: the question text never appears while recording.
    await expect(page.getByTestId('speaking-recorder')).toBeVisible();
    await expect(page.getByText('Do you prefer studying alone or in a group? Why?')).toHaveCount(0);
    await expect(page.getByRole('button', { name: /stop/i })).toHaveCount(0);
    await expect(page).toHaveURL(new RegExp(`/review/submissions/${SUBMISSION_ID}`), { timeout: 90_000 });
    expect(state.attachments).toHaveLength(4);
    expect(state.submits).toBe(1);
    expect(state.wavs).toHaveLength(4);
    for (const wav of state.wavs) {
      expect(wav).toMatchObject({ sampleRate: 16_000, channels: 1, bitsPerSample: 16 });
      expect(wav.rms).toBeGreaterThan(0.01);
    }

    const rubric = page.getByTestId('speaking-review').getByTestId('rubric-score');
    await expect(rubric).toBeVisible({ timeout: 15_000 });
    await expect(rubric.getByText('Delivery', { exact: true })).toBeVisible();
    await expect(rubric.getByText('Language use', { exact: true })).toBeVisible();
    await expect(rubric.getByText('Topic development', { exact: true })).toBeVisible();
    await expect(page.getByTestId('speaking-item-1')).toContainText('Tell me about a time you helped a classmate');
    await expect(page.getByTestId('pronunciation-text').first()).toContainText('chemistry');
    await expectNoSeriousViolations(page);
  });
});
