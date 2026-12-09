"""Checks of the blind discrimination tool: python3 -I -m unittest discover -s tools/blind-discrimination"""

import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import blind  # noqa: E402


class RenderTest(unittest.TestCase):
    def test_hides_keys_and_shows_gaps_as_a_learner_sees_them(self):
        payload = {
            "stimulus": {"title": "Cells", "markup": "Ea{ch} cell h{as} a wall.", "wordCount": 6},
            "items": [{"gapId": "g1", "fullWord": "Each", "answerKey": "Ea{ch}", "ordinal": 1}],
        }
        text = blind.render(payload)
        self.assertIn("Ea__ cell h__ a wall.", text)
        self.assertNotIn("Each", text)
        self.assertNotIn("answer", text.lower())

    def test_speakers_are_numbered_whatever_their_ids(self):
        payload = {
            "stimulus": {
                "speakers": [{"id": "W", "role": "Woman"}],
                "transcript": [{"speaker": "W", "text": "Hi."}, {"speaker": "M", "text": "Hello."}],
            },
            "items": [
                {
                    "prompt": "Why does the woman call?",
                    "options": [{"key": "A", "text": "To ask", "rationale": "A is correct"}],
                    "answerKey": "A",
                    "explanation": "Because",
                }
            ],
        }
        text = blind.render(payload)
        self.assertIn("Speaker 1: Hi.", text)
        self.assertIn("Speaker 2: Hello.", text)
        self.assertIn("A. To ask", text)
        self.assertNotIn("correct", text)
        self.assertNotIn("Because", text)


class ScoreTest(unittest.TestCase):
    def test_binomial_p_value(self):
        self.assertAlmostEqual(blind.binomial_two_sided(20, 40), 1.0)
        self.assertLess(blind.binomial_two_sided(30, 40), 0.01)
        self.assertGreater(blind.binomial_two_sided(24, 40), 0.05)


if __name__ == "__main__":
    unittest.main()
