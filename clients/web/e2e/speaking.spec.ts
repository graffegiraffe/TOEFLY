import { expect, test } from '@playwright/test';
import { expectNoSeriousViolations } from './flows';
import { stubSpeaking, SUBMISSION_ID } from './speaking-stub';

test.describe('US-10 Speaking Listen and Repeat', () => {
  test('consent gate, auto-record without Stop, upload, review highlights', async ({ page }) => {
    const state = await stubSpeaking(page);
    await page.goto('/practice?type=LISTEN_AND_REPEAT');
    await page.getByRole('button', { name: 'Start: office kitchen' }).click();
    await expect(page).toHaveURL(new RegExp(`/speak/${SUBMISSION_ID}$`));
    expect(state.creates).toBe(1);

    await expect(page.getByTestId('speaking-prep-gate')).toBeVisible();
    await page.getByRole('button', { name: 'Test microphone' }).click();
    await expect(page.getByRole('button', { name: 'Continue' })).toBeEnabled({ timeout: 10_000 });
    await page.getByRole('button', { name: 'Continue' }).click();

    await expect(page.getByText(/welcoming new employees/i)).toBeVisible();
    await page.getByRole('button', { name: 'Start', exact: true }).click();

    // Seven 1-second windows with the fake recorder; no Stop control anywhere.
    await expect(page.getByTestId('speaking-recorder')).toBeVisible();
    await expect(page.getByRole('button', { name: /stop/i })).toHaveCount(0);
    await expect(page).toHaveURL(new RegExp(`/review/submissions/${SUBMISSION_ID}`), { timeout: 90_000 });
    expect(state.attachments).toHaveLength(7);
    expect(state.completions).toBe(7);
    expect(state.submits).toBe(1);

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
