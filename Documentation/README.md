# MySlate — Documentation Index

Centralized index for active **MySlate (Option B — K–3 Private AI Tutor)** architecture, strategy, and verification documents. Legacy enterprise LMS specifications are preserved on Git tag `archive/lms-v1-snapshot`.

---

## Documentation Structure

```text
Documentation/
├── README.md                                        # This index
├── plans/
│   └── yc-privatter-k3-tutor-strategy.md            # Option B K-3 Private AI Tutor strategy
├── architecture/
│   ├── database-architecture.md                     # Schema documentation, tables, constraints
│   ├── RELATIONAL_SCHEMA.svg                        # Full relational schema diagram (vector)
│   └── RELATIONAL_SCHEMA.jpg                        # Full relational schema diagram (raster)
└── testing-and-performance/
    ├── 01-unit-and-integration-coverage.md          # JaCoCo coverage analysis
    ├── 02-api-latency-benchmarking.md               # Latency percentiles & SLO targets
    ├── 03-hikaricp-pool-tuning-and-benchmarking.md  # HikariCP pool sizing & saturation stress
    ├── 04-database-and-query-performance.md         # N+1 prevention & EXPLAIN profiling
    ├── GUI_Testing_Report.md                        # End-to-end GUI verification report
    ├── NFR_Test_Report.md                           # Non-functional requirement test report
    └── nfr-screenshots/                             # Captured NFR execution outputs
```

## Key Top-Level References
- [implementation_plan.md](file:///d:/Project/MySlate/implementation_plan.md) — Phased execution roadmap (Phases 1–5)
- [FR-IMPLEMENTATION-ROADMAP.md](file:///d:/Project/MySlate/FR-IMPLEMENTATION-ROADMAP.md) — Option B module keep/internal/sunset disposition
- [bugs.md](file:///d:/Project/MySlate/bugs.md) — Verified bug audit & Phase 3+ resolution tracking
- [AGENTS.md](file:///d:/Project/MySlate/AGENTS.md) — Mandatory guardrails, schema sync, and secret protection rules
