# MySlate — verification findings and implementation plan

> [!NOTE]
> **Active Strategy Pivot (2026-12-15 — Option B Selected):** This checklist was authored during the Nov 16 enterprise-LMS portfolio audit (`archive/lms-v1-snapshot`). Active engineering now follows **Option B Only** — repositioning **MySlate** as a consumer K–3 Private AI Tutor — tracked in [implementation_plan.md](file:///d:/Project/MySlate/implementation_plan.md) and [yc-privatter-k3-tutor-strategy.md](file:///d:/Project/MySlate/Documentation/plans/yc-privatter-k3-tutor-strategy.md). The verification/reconciliation rules below still apply before publishing any benchmark claims on the portfolio or README.

Last updated: 2026-11-16. Repo: https://github.com/Elite407/MySlate (private, MIT)
Audited from a clone of both branches at `pushedAt` 2026-11-09.
Companion files: `PORTFOLIO_TODO.md` (site-wide), `FTFD_TODO.md`.

**Attribution:** per your instruction, MySlate is presented as entirely your own work — not a group project, no other contributors. Section 6 lists the two places in the repo that currently say otherwise, so you can decide what to do with them.

---

## 0. Repository facts (verified)

| Item | Value |
|---|---|
| Visibility | Private, MIT licence, created 2026-11-07, last push 2026-11-09 |
| Branches | `main` (2 commits) and `pranamya` (1 commit ahead of main) |
| Languages | Java 578 KB, HTML 367 KB, JavaScript 328 KB, Dockerfile 4 KB, CSS 5 KB |
| Backend | Spring Boot 3.3.4, Java 17/21, Spring Security, Spring Data JPA, JJWT 0.12.5 |
| Frontend | React 19, Vite, Tailwind, Axios, Context API |
| Database | Neon serverless PostgreSQL; local Docker Compose fallback |
| Controllers | 13 |
| Services | 14 |
| Test files | 34 |
| `@Test` methods | 549, plus 4 `@ParameterizedTest` |
| CI/CD | `.github/workflows/ci.yml` (8 KB), `cd.yml` (6.9 KB) |
| Documentation | ~20 markdown files, including `user-stories.md` (92 KB) and `functional-requirements.md` (24 KB) |

---

## 1. P0 — the performance claims are not evidenced in the repo

**This is the most important item in any of the three files. Read it before changing anything.**

### 1.1 What the site and resume currently claim

Your resume says, and I moved this to the site's **hero stat** and made it the lead case study:

> Traced 6–13 s catalog latency under k6 load to a 5N+1 query pattern on a remote DB; fixed it with 3 batched JPQL queries and a Cache (explicit invalidation, stampede protection). Cut catalog **p95 from 7.7 s to 118 ms (65×)** and throughput from **3 to 290 req/s**; k6 p95 at 100 users fell **13 s → 6.5 ms**.

### 1.2 What is actually in the repository

I searched both branches, all file types, for every number and term in that claim:

| Term searched | Found in repo? |
|---|---|
| `Caffeine` | **No** — not in `pom.xml`, not in any `.java` file |
| `@Cacheable` / `CacheManager` / `@EnableCaching` | **No** — no caching layer exists |
| `stampede` | **No** |
| `5N+1` | **No** |
| `7.7` / `118` / `290` / `65×` / `6.5 ms` | **No** (the only byte-level matches were inside PNG and pack files) |

What *does* exist, added 2026-11-09 on the **`pranamya` branch only** (commit "docs: organize testing and add REST API latency & HikariCP benchmarking suite"):
- `benchmarks/k6-load-test.js` — a load harness. Its thresholds are **targets** (`p(95)<150`), not results.
- `benchmarks/benchmark-runner.py`, `benchmarks/hikaricp-stress-simulator.py` — harnesses. The README shows a **"Sample Output"** block (70.42 req/s), which is illustrative, not a recorded run.
- `Documentation/testing-and-performance/02-api-latency-benchmarking.md` — explains why percentiles matter and sets **SLO targets** per endpoint. Its latency chart (28/45/82/135/290/580 ms) is an illustration of what a distribution looks like.
- `Documentation/testing-and-performance/04-database-and-query-performance.md` — explains the N+1 problem **generically** ("fetching a list of 20 courses… 41 database round trips") and shows three example fixes.
- Real JPQL `JOIN FETCH` in `CourseRepository.findByStatus` and the search query, which is genuine N+1 avoidance.

### 1.3 The honest reading

The repo contains **the benchmarking infrastructure and the reasoning**, but **no recorded before/after measurement**, and **no cache implementation at all**. There are innocent explanations — you may have run the benchmarks locally and not committed the output, or done the cache work in an uncommitted working tree. But as the repo stands today, someone who gets access cannot verify a single one of those numbers, and will find no Caffeine dependency.

Note also that the repo's own document describes a **1 + N + N = 41-query** pattern for 20 courses, which is "2N+1", not "5N+1". If the figure five came from somewhere specific, it needs to be the thing you can point to.

**This matters more than anything else on the site** because I put `7.7s → 118ms` in the hero, where it is the first number a visitor reads, and because the whole point of the de-theming work was that every claim should survive scrutiny.

### 1.4 What to do — pick one

**Option A (best, ~half a day): make the claim true and provable.**
1. Merge `pranamya` into `main` so the benchmark suite is on the default branch.
2. Capture a **baseline**: run `k6 run benchmarks/k6-load-test.js` against the current code. Save the raw k6 summary to `benchmarks/results/baseline-<date>.json` and `.txt`.
3. Implement the optimisation you describe: batched queries and/or a cache. If you want the Caffeine claim to be true, add `com.github.ben-manes.caffeine:caffeine`, `@EnableCaching`, and a cache on the catalog read with explicit invalidation on course publish/update.
4. Re-run the identical k6 scenario. Save to `benchmarks/results/optimised-<date>.json`.
5. Write `Documentation/testing-and-performance/05-catalog-optimisation-results.md`: hardware, dataset size, scenario, before/after table, and the commit SHA for each run.
6. Publish only the numbers in that file.

**Option B (fastest, honest today): soften the claim to what you can prove.**
Rewrite the site and resume around what the repo supports:
- JPQL `JOIN FETCH` to avoid N+1 on the catalog query (real, in `CourseRepository`).
- Composite indexes in `db/02-indexes.sql` (real).
- `@Transactional(readOnly = true)` on read paths (check it is actually applied).
- A benchmarking suite with defined SLOs (real, and defining SLOs before optimising is itself a good signal).
Then the headline becomes something like **"designed the SLOs and load-test harness; eliminated catalog N+1 with JOIN FETCH"** — weaker, but unassailable.

**Interim (do this today either way).** Until Option A is complete, the hero stat and the MySlate metric tiles should not assert `7.7s → 118ms`. Replace the hero stat with a number you can defend right now — the Retail `5.42% MAPE` you just verified, or the test-suite figure once section 2 is settled.

**Done when.** Every number in the MySlate case study maps to a file in the repo that a reader could open.

---

## 2. P0 — settle the test count (541 vs 566 vs 549)

**Why.** Three different numbers are in circulation:

| Source | Tests | Branch coverage |
|---|---|---|
| `Documentation/guides-and-reports/test-coverage-report.md` (dated 2026-11-08) | 541 | 90% |
| Your resume | 566 | 88% |
| My count of `@Test` annotations in the repo | 549 (+4 `@ParameterizedTest`) | — |
| Current site copy | 566 | 88% |

The three are **reconcilable**: a `@ParameterizedTest` expands into several executed cases, so 549 methods can report as 566 executed tests. The committed report (541) predates the last push, so it is simply older.

**Do.**
1. Run `cd backend && mvn clean test jacoco:report -B`.
2. Take the Surefire total from the output line `Tests run: N, Failures: 0, Errors: 0, Skipped: 0`.
3. Take instruction/branch coverage from `backend/target/site/jacoco/index.html`.
4. Update `test-coverage-report.md`, the site, and the resume to that single set of numbers, and state the date.

**Done when.** One number, one date, same in all three places.

---

## 3. P0 — sentences in the case study I wrote that need your confirmation

These are carried over from `PORTFOLIO_TODO.md` section 1.3, now with what the audit showed.

| # | Claim on the site | Audit result | Action |
|---|---|---|---|
| 1 | "fanning out into five additional queries per course" | Repo doc describes 2N+1 (41 queries for 20 courses), not 5N+1 | Correct the multiplier or cite the real measurement |
| 2 | "cost was dominated by round trips" | Plausible for Neon (remote DB), but unmeasured in repo | Measure or soften |
| 3 | "same k6 scripts before and after, on the same remote Neon instance" | No recorded runs exist | Remove until Option A is done |
| 4 | "cache holds only role-agnostic data… per-user access control stays out" | **No cache exists in the repo** | Remove, or implement per Option A |
| 5 | "path-filtered CI so only affected modules rebuild" | `ci.yml` exists (8 KB) — verify it actually uses path filters | Open the workflow and confirm |
| 6 | "Coverage is the side effect; the point was being able to change the query layer safely" | Invented motive on my part | Confirm or delete |
| 7 | "33 test classes, services at 97%, all 13 controllers covered" | Report says 33 classes / 97% service / 100% controller; repo now has **34** test files | Refresh with section 2's run |
| 8 | "k6 p95 at 100 users fell 13 s → 6.5 ms" | Not in repo; also 6.5 ms conflicts with the 118 ms catalog p95 | Explain both scenarios or drop one |

**Done when.** Nothing remains in the case study that you could not open the repo and prove.

---

## 4. P1 — what the repo supports that the site does *not* yet use

You are **under-selling** several real things while over-claiming one. These are all verifiable today:

- **Breadth of the API.** 13 controllers, 14 services, role-based access for student/instructor/admin, account lifecycle states (`active`, `pending`, `suspended`, `rejected`).
- **Real security work.** JWT via JJWT 0.12.5, OTP flow, Google sign-in, and a `JwtAuthenticationFilter` that revokes suspended accounts mid-session — the coverage report notes this filter landed as a security fix between two JaCoCo runs. That is a good, specific story.
- **Genuine test depth.** 34 test files including `JwtAuthenticationFilterBranchTest` (branch-targeted testing) and `ApiErrorHandlingMockMvcTest` (error-path coverage). Branch-targeted tests are a more sophisticated signal than a coverage percentage.
- **Four JaCoCo screenshots already exist** at `Documentation/guides-and-reports/images/jacoco-coverage/01-before-overall.png` through `04-after-controller-package.png`. These are usable as case-study visuals immediately, even with the repo private.
- **Serious requirements work.** `user-stories.md` is 92 KB, `functional-requirements.md` 24 KB, plus epics, an `epic-conflicts.md`, six feature specs and two phase plans. Most student projects have none of this. One bullet about writing and reconciling requirements (including deliberately tracking epic conflicts) is worth more than a coverage percentage.
- **CI and CD workflows** both exist and are substantial.

**Do.** Add a bullet for the JWT/suspended-account security fix, one for requirements work, and use the JaCoCo screenshots as the first visual.

---

## 5. P1 — visuals (the case study has none)

The repo is private, which is not a reason to have no images.

**Available now:** the four JaCoCo coverage screenshots above.
**Worth producing:** an architecture diagram (React → Spring Boot → Neon, with the JWT filter in the request path); a screenshot or two of the student and instructor dashboards; and, after Option A, a before/after latency chart.

Use the `shots: [{src, alt, caption}]` mechanism you have already built for the Retail project. Copy images into `images/projects/` and compress to under ~150 KB.

**Done when.** The lead case study has at least three images with meaningful alt text.

---

## 6. P1 — two lines that contradict the sole-authorship framing

You have told me MySlate is entirely your own work, and the case study says so. Flagging these only because they are in **your own repo** and a reader with access would see them:

- `README.md` line 69: `│   └── archive/                   # Preserved legacy group project documents`
- `Documentation/README.md` lines 54–55: `archive/  # Historical reference & preserved group project specs` → `legacy-group-specs/  # Preserved group project documents (local archive)`

The `Documentation/archive/` directory is **not actually committed** (it is local-only), so only the two descriptions exist in the repo.

**Do.** If the platform is wholly yours, these two lines should be reworded or removed before the repo goes public, so the repo and the portfolio tell the same story. If some early scaffolding did come from coursework, one neutral clause in the case study costs nothing and removes the risk entirely. Your call — just make the repo and the site agree.

**Done when.** `grep -ri "group project" .` in the repo returns nothing that contradicts the portfolio.

---

## 7. P2 — repository hygiene before going public

- [ ] **Merge `pranamya` into `main`.** Right now the default branch lacks the benchmarking suite, so a visitor sees less than you have.
- [ ] **Two commits on `main`** ("Initial commit", "feat: initialize MySlate platform with revamped architecture and documentation"). A squashed history is fine, but it shows no development process. Going forward, commit in meaningful increments — reviewers do read commit history on a portfolio project.
- [ ] **Check for secrets** before flipping to public: `backend/src/main/resources/application.properties` is documented as holding the Neon URL, username and password. Confirm real credentials were never committed (`git log -p -- backend/src/main/resources/application.properties`). If they were, rotate the Neon credentials — removing the file does not remove it from history.
- [ ] **Seeded test credentials** (`password123`, `admin@olp.com`) are in the README. Fine for a demo, but make sure no deployed instance uses them.
- [ ] **`AGENTS.md`** is committed. Harmless, but decide whether you want it public.
- [ ] Add a repo description and topics — both are currently empty.
- [ ] Consider a short "Performance" section in the README once section 1 is resolved; it is the thing you most want a reviewer to find.

---

## 8. Suggested order

1. **Section 2** — run the tests, get the real number (15 minutes).
2. **Section 1.4 interim** — take `7.7s → 118ms` out of the hero today.
3. **Section 1.4 Option A** — baseline, optimise, re-measure, document (half a day). Fall back to Option B if you would rather not do the work now.
4. **Section 3** — fix or cut each sentence.
5. **Sections 4 and 5** — add the under-sold material and the JaCoCo visuals.
6. **Sections 6 and 7** — before making the repo public.

---

## 9. Questions only you can answer

1. Where did `7.7 s → 118 ms`, `3 → 290 req/s` and `65×` come from — a local run you did not commit, or an estimate? This decides Option A versus Option B.
2. Was a cache ever implemented, or was Caffeine planned? (Nothing in the repo references it.)
3. Does `ci.yml` actually use path filters?
4. Why does the resume say 5N+1 when the repo's own document describes 2N+1?
5. Do you want the `pranamya` branch merged into `main`, or kept separate?
