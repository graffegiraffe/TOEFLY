#!/usr/bin/env python3
"""Blind discrimination of generated and real item sets (docs/08 §11, docs/12 stage 9, decision 18).

The author reads 20 generated and 20 real sets of the same task types, shuffled and shown the way a learner sees them,
and guesses which were generated. Generated sets read as real when the author does about as well as a coin.

    python3 -I tools/blind-discrimination/blind.py sample --generated services/content-factory/target/evals/generated-sets.jsonl
    # fill out/answer-sheet.csv: guess G (generated) or R (real), confidence 1-3
    python3 -I tools/blind-discrimination/blind.py score

Real sets come from content_db of the stand and never leave out/, which Git ignores: their texts belong to the book
publishers (README, Educational content).
"""

from __future__ import annotations

import argparse
import csv
import json
import math
import os
import random
import re
import shlex
import subprocess
import sys
from collections import Counter, defaultdict
from pathlib import Path

HERE = Path(__file__).resolve().parent
OUT = HERE / "out"
DEFAULT_PSQL = "docker exec -i toefly-postgres-1 psql -U postgres -d content_db -At"

# What a learner never sees, and fields whose wording or layout would give the origin away.
SKIP = {
    "audio", "scenarioAudio", "url", "voiceId", "accent", "origin", "explanation", "rationale", "answerKey",
    "acceptedAnswers", "acceptedKeys", "fullWord", "prefix", "suffix", "gapId", "ordinal", "subskill", "wordCount",
    "durationSeconds", "durationEstimated", "modelAnswer", "modelAnswers", "keyPoints", "rubricId", "maxScore",
    "timeLimitSeconds", "responseSeconds", "distractorChunkId", "template", "minWords", "questionType",
    "exerciseType", "grammarTopic", "unitRef", "domain", "id", "speakers", "itemId", "skill", "skills",
}
STIMULUS_ORDER = [
    "title", "genre", "course", "professor", "students", "subject", "recipient", "scenario", "contextLine", "markup",
    "paragraphs", "messages", "transcript", "bullets", "instructions", "wordBank",
]
ITEM_ORDER = ["prompt", "sentence", "text", "chunks", "options"]
TYPE_NAMES = {
    "COMPLETE_THE_WORDS": "Reading: Complete the Words",
    "READ_DAILY_LIFE": "Reading: Read in Daily Life",
    "READ_ACADEMIC_PASSAGE": "Reading: Read an Academic Passage",
    "LISTEN_CHOOSE_RESPONSE": "Listening: Choose a Response",
    "LISTEN_CONVERSATION": "Listening: Conversation",
    "LISTEN_ANNOUNCEMENT": "Listening: Announcement",
    "LISTEN_ACADEMIC_TALK": "Listening: Academic Talk",
    "BUILD_A_SENTENCE": "Writing: Build a Sentence",
    "WRITE_EMAIL": "Writing: Write an Email",
    "WRITE_ACADEMIC_DISCUSSION": "Writing: Academic Discussion",
    "LISTEN_AND_REPEAT": "Speaking: Listen and Repeat",
    "TAKE_AN_INTERVIEW": "Speaking: Take an Interview",
}
GAP = re.compile(r"\{([^{}]*)\}")


# ---- rendering: the set as a learner reads it ----


def render(payload: dict) -> str:
    speakers: dict[str, str] = {}
    lines: list[str] = []
    stimulus = payload.get("stimulus") or {}
    for key in ordered(stimulus, STIMULUS_ORDER):
        lines += block(key, stimulus[key], speakers, 0)
    for number, item in enumerate(payload.get("items") or [], start=1):
        lines.append("")
        lines.append(f"**{number}.**")
        if isinstance(item, dict):
            for key in ordered(item, ITEM_ORDER):
                lines += block(key, item[key], speakers, 1)
    return "\n".join(lines).strip() + "\n"


def ordered(node: dict, first: list[str]) -> list[str]:
    keys = [k for k in first if k in node and k not in SKIP]
    return keys + sorted(k for k in node if k not in SKIP and k not in first)


def block(key: str, value, speakers: dict[str, str], depth: int) -> list[str]:
    pad = "  " * depth
    if value is None or value == "" or value == []:
        return []
    if key == "markup" and isinstance(value, str):
        return [pad + GAP.sub(lambda m: "_" * max(2, len(m.group(1))), value)]
    if isinstance(value, str):
        return [pad + value] if key in ("text", "prompt", "sentence", "markup") else [f"{pad}*{label(key)}:* {value}"]
    if isinstance(value, (int, float, bool)):
        return []
    if isinstance(value, list):
        out: list[str] = []
        for entry in value:
            out += entry_lines(entry, speakers, pad)
        return ([f"{pad}*{label(key)}:*"] if key not in ("options", "transcript", "paragraphs") else []) + out
    if isinstance(value, dict):
        out = [f"{pad}*{label(key)}:*"]
        for sub in ordered(value, []):
            out += block(sub, value[sub], speakers, depth + 1)
        return out
    return []


def entry_lines(entry, speakers: dict[str, str], pad: str) -> list[str]:
    if isinstance(entry, str):
        return [f"{pad}{entry}", ""] if len(entry) > 120 else [f"{pad}- {entry}"]
    if not isinstance(entry, dict):
        return []
    if "speaker" in entry and "text" in entry:
        who = speakers.setdefault(str(entry["speaker"]), f"Speaker {len(speakers) + 1}")
        return [f"{pad}{who}: {entry['text']}"]
    if "key" in entry and "text" in entry:
        return [f"{pad}{entry['key']}. {entry['text']}"]
    if "from" in entry and "body" in entry:
        return [f"{pad}From {entry.get('from')}: {entry.get('body')}"]
    if "text" in entry and len(entry) <= 3:
        return [f"{pad}- {entry['text']}"]
    out: list[str] = []
    for key in ordered(entry, []):
        out += block(key, entry[key], speakers, len(pad) // 2 + 1)
    return out


def label(key: str) -> str:
    return re.sub(r"(?<!^)([A-Z])", r" \1", key).capitalize()


# ---- sources ----


def read_jsonl(path: Path) -> list[dict]:
    rows = []
    for line in path.read_text(encoding="utf-8").splitlines():
        if line.strip():
            rows.append(json.loads(line))
    return rows


def from_db(psql: str, provenance: str) -> list[dict]:
    query = (
        "select json_build_object('itemSetId', id, 'taskType', task_type, 'topic', topic, 'payload', payload)::text "
        f"from item_set where provenance = '{provenance}' and exam_format = 'TOEFL_2026' "
        "and status in ('APPROVED', 'IN_REVIEW') and task_type not like 'LEGACY%'"
    )
    if provenance == "EXTRACTED":
        query += " and status = 'APPROVED'"
    result = subprocess.run(shlex.split(psql) + ["-c", query], capture_output=True, text=True, check=True)
    return [json.loads(line) for line in result.stdout.splitlines() if line.strip()]


# ---- sample ----


def sample(args: argparse.Namespace) -> int:
    rng = random.Random(args.seed)
    generated: list[dict] = []
    for path in args.generated or []:
        generated += read_jsonl(Path(path))
    if args.db_generated:
        generated += from_db(args.psql, "GENERATED")
    generated = [g for g in generated if g.get("taskType") in TYPE_NAMES]
    seen: set[str] = set()
    generated = [g for g in generated if not (g["itemSetId"] in seen or seen.add(g["itemSetId"]))]
    real = [r for r in from_db(args.psql, "EXTRACTED") if r.get("taskType") in TYPE_NAMES]
    if not generated:
        print("No generated sets: run the item-generation evals or pass --db-generated.", file=sys.stderr)
        return 1

    # Round-robin over the types, so every generated type is in the sample.
    by_type: dict[str, list[dict]] = defaultdict(list)
    for g in generated:
        by_type[g["taskType"]].append(g)
    for sets in by_type.values():
        rng.shuffle(sets)
    picked: list[dict] = []
    while len(picked) < args.per_side and any(by_type.values()):
        for t in sorted(by_type):
            if by_type[t] and len(picked) < args.per_side:
                picked.append(by_type[t].pop())

    # A real set of the same type for every generated one; another type only when the bank has none left.
    real_by_type: dict[str, list[dict]] = defaultdict(list)
    for r in real:
        real_by_type[r["taskType"]].append(r)
    for sets in real_by_type.values():
        rng.shuffle(sets)
    pool = [r for sets in real_by_type.values() for r in sets]
    rng.shuffle(pool)
    matched: list[dict] = []
    used: set[str] = set()
    for g in picked:
        options = [r for r in real_by_type[g["taskType"]] if r["itemSetId"] not in used]
        choice = options[0] if options else next((r for r in pool if r["itemSetId"] not in used), None)
        if choice is not None:
            matched.append(choice)
            used.add(choice["itemSetId"])

    cards = [("GENERATED", g) for g in picked] + [("REAL", r) for r in matched]
    rng.shuffle(cards)
    OUT.mkdir(exist_ok=True)
    key = []
    md = [
        "# Blind discrimination",
        "",
        f"{len(cards)} sets, shown as a learner reads them. Mark each card in answer-sheet.csv: G if you think it was",
        "generated, R if it comes from a book, and your confidence (1 unsure, 2 likely, 3 sure). Do not open key.json",
        "until you have finished.",
        "",
    ]
    for number, (origin, card) in enumerate(cards, start=1):
        label_ = f"C{number:02d}"
        md += ["---", "", f"## {label_} · {TYPE_NAMES[card['taskType']]}", "", render(card["payload"]), ""]
        key.append({"card": label_, "origin": origin, "taskType": card["taskType"], "itemSetId": card["itemSetId"]})
    (OUT / "cards.md").write_text("\n".join(md), encoding="utf-8")
    (OUT / "key.json").write_text(json.dumps(key, indent=2) + "\n", encoding="utf-8")
    with (OUT / "answer-sheet.csv").open("w", newline="", encoding="utf-8") as sheet:
        writer = csv.writer(sheet)
        writer.writerow(["card", "guess", "confidence", "note"])
        for entry in key:
            writer.writerow([entry["card"], "", "", ""])
    print(f"{len(picked)} generated + {len(matched)} real sets in {OUT / 'cards.md'}")
    if len(picked) < args.per_side or len(matched) < len(picked):
        print(f"Warning: the experiment asks for {args.per_side} + {args.per_side}; generate more sets first.")
    return 0


# ---- score ----


def binomial_two_sided(k: int, n: int) -> float:
    """Exact two-sided p-value of k successes out of n against a fair coin."""
    if n == 0:
        return 1.0
    probabilities = [math.comb(n, i) / 2**n for i in range(n + 1)]
    observed = probabilities[k]
    return min(1.0, sum(p for p in probabilities if p <= observed + 1e-12))


def score(args: argparse.Namespace) -> int:
    key = {entry["card"]: entry for entry in json.loads((OUT / "key.json").read_text(encoding="utf-8"))}
    answered = []
    with (OUT / "answer-sheet.csv").open(newline="", encoding="utf-8") as sheet:
        for row in csv.DictReader(sheet):
            guess = (row.get("guess") or "").strip().upper()[:1]
            if guess in ("G", "R") and row["card"] in key:
                answered.append((key[row["card"]], guess, (row.get("confidence") or "").strip()))
    if not answered:
        print("answer-sheet.csv has no guesses yet", file=sys.stderr)
        return 1
    correct = sum(1 for entry, guess, _ in answered if (guess == "G") == (entry["origin"] == "GENERATED"))
    n = len(answered)
    accuracy = correct / n
    p = binomial_two_sided(correct, n)
    caught = Counter(entry["origin"] for entry, guess, _ in answered if (guess == "G") == (entry["origin"] == "GENERATED"))
    totals = Counter(entry["origin"] for entry, _, _ in answered)
    per_type: dict[str, list[int]] = defaultdict(lambda: [0, 0])
    for entry, guess, _ in answered:
        per_type[entry["taskType"]][1] += 1
        if (guess == "G") == (entry["origin"] == "GENERATED"):
            per_type[entry["taskType"]][0] += 1
    verdict = (
        "the author cannot tell generated sets from real ones (accuracy close to chance)"
        if p >= 0.05
        else "the author tells generated sets apart better than chance"
    )
    lines = [
        "# Blind discrimination: result",
        "",
        f"- Answered: {n} of {len(key)} cards",
        f"- Correct: {correct} ({accuracy:.0%}); exact two-sided binomial test against 50%: p = {p:.3f}",
        f"- Generated recognised as generated: {caught['GENERATED']} of {totals['GENERATED']}",
        f"- Real recognised as real: {caught['REAL']} of {totals['REAL']}",
        f"- Verdict: {verdict}",
        "",
        "| Task type | Correct |",
        "|---|---|",
    ]
    for task_type in sorted(per_type):
        right, total = per_type[task_type]
        lines.append(f"| {TYPE_NAMES.get(task_type, task_type)} | {right} of {total} |")
    (OUT / "result.md").write_text("\n".join(lines) + "\n", encoding="utf-8")
    print("\n".join(lines))
    return 0


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = parser.add_subparsers(dest="command", required=True)
    s = sub.add_parser("sample", help="build the cards, the answer sheet and the hidden key in out/")
    s.add_argument("--generated", action="append", help="JSONL of generated sets (the item-generation evals)")
    s.add_argument("--db-generated", action="store_true", help="also take GENERATED sets of content_db")
    s.add_argument("--per-side", type=int, default=20)
    s.add_argument("--seed", type=int, default=int.from_bytes(os.urandom(4), "big"))
    s.add_argument("--psql", default=os.environ.get("TOEFLY_PSQL", DEFAULT_PSQL))
    s.set_defaults(run=sample)
    c = sub.add_parser("score", help="score out/answer-sheet.csv against out/key.json")
    c.set_defaults(run=score)
    args = parser.parse_args(argv)
    return args.run(args)


if __name__ == "__main__":
    sys.exit(main())
