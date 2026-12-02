import { describe, expect, it } from 'vitest';
import type { AssessedWord } from '@/api/generated/speech';
import type { ItemSet } from '@/api/generated/content';
import { defaultResponseSeconds, highlightWords, isSpeakingType, speakingContentOf, weakPhonemes } from './speaking';

describe('speaking helpers', () => {
  it('detects Speaking task types', () => {
    expect(isSpeakingType('LISTEN_AND_REPEAT')).toBe(true);
    expect(isSpeakingType('TAKE_AN_INTERVIEW')).toBe(true);
    expect(isSpeakingType('WRITE_EMAIL')).toBe(false);
  });

  it('computes the Listen and Repeat window from word count (docs/03 §4.11)', () => {
    expect(defaultResponseSeconds(8)).toBe(10);
    expect(defaultResponseSeconds(3)).toBe(8);
    expect(defaultResponseSeconds(40)).toBe(12);
  });

  it('reads stamped Speaking items and fills missing responseSeconds', () => {
    const itemSet = {
      taskType: 'LISTEN_AND_REPEAT',
      payload: {
        stimulus: { scenario: 'At the desk' },
        items: [
          { ordinal: 2, itemId: 'b', text: 'Second line here today.', wordCount: 4 },
          {
            ordinal: 1,
            itemId: 'a',
            text: 'Welcome.',
            wordCount: 1,
            responseSeconds: 8,
            audio: { url: 'https://cdn.example/a.mp3', origin: 'TTS', accent: 'US', durationSeconds: 1 },
          },
        ],
      },
    } as unknown as ItemSet;
    const content = speakingContentOf(itemSet);
    expect(content.stimulus.scenario).toBe('At the desk');
    expect(content.items.map((item) => item.itemId)).toEqual(['a', 'b']);
    expect(content.items[0]?.responseSeconds).toBe(8);
    expect(content.items[1]?.responseSeconds).toBe(8);
    expect(content.items[0]?.audio?.url).toContain('a.mp3');
  });

  it('maps pronunciation words to highlight tones', () => {
    const words = [
      { word: 'good', accuracy: 90, errorType: 'None', offsetMs: 0, durationMs: 100, phonemes: [] },
      { word: 'mid', accuracy: 70, errorType: 'None', offsetMs: 100, durationMs: 100, phonemes: [] },
      {
        word: 'bad',
        accuracy: 40,
        errorType: 'Mispronunciation',
        offsetMs: 200,
        durationMs: 100,
        phonemes: [{ ipa: 'θ', score: 30 }],
      },
      { word: 'gone', accuracy: 0, errorType: 'Omission', offsetMs: 0, durationMs: 0, phonemes: [] },
      { word: 'extra', accuracy: 50, errorType: 'Insertion', offsetMs: 300, durationMs: 80, phonemes: [] },
    ] as AssessedWord[];
    const highlighted = highlightWords(words);
    expect(highlighted.map((word) => word.tone)).toEqual(['ok', 'warn', 'bad', 'omission', 'insertion']);
    expect(weakPhonemes(highlighted)).toEqual(['θ']);
  });
});
