# Blind discrimination

The experiment of docs/12 stage 9: the author reads 20 generated and 20 real item sets of the same task types, shown
the way a learner sees them, and guesses which were generated. Generated sets pass when the guesses are no better
than chance (exact binomial test, p ≥ 0.05).

```bash
# 1. Generated sets: the live item-generation evals write them to target/evals/generated-sets.jsonl
python3 -I tools/blind-discrimination/blind.py sample \
  --generated services/content-factory/target/evals/generated-sets.jsonl --db-generated
# 2. Read out/cards.md, fill out/answer-sheet.csv (G or R, confidence 1-3); do not open out/key.json
# 3. Score
python3 -I tools/blind-discrimination/blind.py score
```

Real sets are read from `content_db` of the stand (`TOEFLY_PSQL` overrides the psql command). Everything lands in
`out/`, which Git ignores: the real texts belong to their publishers.
