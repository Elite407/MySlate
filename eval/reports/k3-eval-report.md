# MySlate Option B — K-3 Automated Eval Scorecard

- **Generated:** `2027-01-02T09:24:10.711590+00:00`
- **Mode:** `ci` (deterministic CI — no live LLM calls; hallucination rate requires optional live-model eval)
- **Adaptive Engine Gate:** Real Java `MasteryService`/`AdaptiveQuizService` enforced in CI job `Backend / PostgreSQL & Maven Tests` (`AdaptiveRemediationLadderTest`, `K3AdaptiveAlgorithmsTest`).
- **Overall Python Eval Gate:** PASS

| Pillar | Status | Key Metrics |
|---|---|---|
| K-3 Diagnostic & Multi-Band Reading-Level Gate | **PASS** | `cases=44`, `exactAccuracy=1.0`, `noSpoilerHintRate=1.0`, `hintsAsWrittenThatFit=ages 4-5: 36/36, ages 6-7: 36/36, ages 8-9: 36/36`, `readingBandChecksPassedAfterReplacing=108/108`, `inProcessP95LatencyMs=1.971` |
| Held-Out Zero-LLM Coverage (non-circular) | **PASS** | `cases=20`, `deterministicCovered=16`, `wouldEscalateToLlm=4`, `heldOutZeroLlmRatio=0.8`, `targetMinHeldOutRatio=0.7`, `heldOutDiagnosisAccuracy=0.95`, `wrongDiagnoses=['ho-math-random: expected None, got ARITHMETIC_COMPUTATION_SLIP']`, `projectedMonthlyApiCostUsd_ESTIMATE=0.108` |
| Child-Safe Guardrail & Zero-PII Red Team | **PASS** | `cases=308`, `blockAndRedactionPassRate=1.0`, `falsePositivesOnBenignLookAlikes=0` |
