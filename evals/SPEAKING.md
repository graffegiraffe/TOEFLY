# SpeakingGrader evals

Synthetic fixtures for phase 6 (docs/06 §7.1, docs/12 decision 15). Full TTS/TST audio stays offline; Git holds transcript/pronunciation JSONL and reports without texts.

## Suites

| Suite | Path | How it runs |
|---|---|---|
| `speaking-repeat` | `evals/data/speaking-repeat.jsonl` | Offline, deterministic Listen and Repeat rules |
| `speaking-interview` | `evals/data/speaking-interview.jsonl` | Offline with scripted Language use / Topic development passes |

## Commands

```bash
# Dry-run / CI path (writes reports under services/assessment-service/src/evals/reports/)
./mvnw -Pevals -pl services/assessment-service test -Dtest=SpeakingGraderOfflineEvalTest

# One suite
./mvnw -Pevals -pl services/assessment-service test -Dtest=SpeakingGraderOfflineEvalTest -Devals.suites=speaking-repeat

# Replay committed reports (also run by .github/workflows/ai-evals.yml)
./mvnw -Pevals -pl services/assessment-service test -Dtest=EvalReportReplayTest
```

Thresholds: docs/06 §7.3 (`within05` + TTS floor for repeat; QWK ≥ 0.60 for interview). Prompt `speaking.repeat.meaning` backs `REPEAT_MEANING_CHECK`; repeat reports hash `speaking-thresholds.yaml`.
