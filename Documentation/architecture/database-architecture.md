# Database

PostgreSQL: Neon in production, Docker Compose locally. Flyway applies `backend/src/main/resources/db/migration/`
when the backend starts, and Hibernate only validates (`ddl-auto=validate`). Never edit a migration that has shipped.

`db/01-schema.sql`, `db/02-indexes.sql` and `db/03-seed.sql` mirror the migrations for CI. Never run the seed on Neon:
it gives the demo parent a well-known development password.

## Local database

```bash
docker compose up -d      # PostgreSQL on localhost:5432 and Redis
docker compose down -v    # remove it, including all data
```

Set `DEMO_DATA_ENABLED=true` for the demo family (`demo.parent@myslate.example`, three children).

## Main tables

| Area | Tables |
| :--- | :--- |
| Parents and children | `users`, `child_profiles`, `parental_consents`, `two_factor_tokens` |
| Curriculum | `courses` (one each for arithmetic, reading and writing), `subtopics`, `questions`, `question_subtopics`, `question_stats` |
| Practice | `adaptive_quiz_sessions`, `adaptive_served_questions`, `student_subtopic_mastery`, `mastery_snapshots` |
| Safety and reports | `child_safety_events`, `parent_digest_events`, `ai_token_usage` |
| Family plan | `family_subscriptions`, `family_payments` |

A child never has a login, email address or phone number. `child_profiles.parent_id` ties each child to a parent.

## Unused tables

MySlate began as an adult course platform. The migrations up to V18 also created its tables (enrolments, exams,
instructor payouts and so on). The code no longer uses them.
