# 02. Interactive Assessments & Proctored Exams Specification

**Subsystem:** MySlate Assessment & Examination Engine  
**Target Roles:** Instructor (`ROLE_INSTRUCTOR`), Student (`ROLE_STUDENT`), Admin (`ROLE_ADMIN`)  
**Status:** Unified Specification (consolidates legacy Person 1 & Person 2 quiz/exam FRs)

---

## 1. Overview & Vision

Assessments in MySlate serve two distinct pedagogical purposes:
1. **Formative Practice Quizzes:** Low-stakes, instant feedback checks embedded inside lessons to reinforce learning without stress.
2. **Summative Formal Exams:** High-stakes, scheduled, timed examinations with browser lockdown, proctoring event telemetry, and multi-question difficulty pools.

Both assessment models draw from a unified, reusable **Instructor Question Bank**.

```mermaid
flowchart TD
    subgraph "Instructor Authoring"
        QB["Central Question Bank\n(Difficulty: Easy/Medium/Hard\nTypes: MCQ, MSQ, True/False, Coding, Descriptive)"]
        QB -->|Curate / Link| Quiz["Formative Quiz\n(Untimed or Soft-Timed, Instant Auto-Grading)"]
        QB -->|Randomized Pool or Fixed Set| Exam["Formal Exam\n(Scheduled, Hard Timed, Fullscreen Proctoring)"]
    end

    subgraph "Student Exam Runner"
        Exam --> Consent["Proctoring Consent Screen & System Check"]
        Consent --> Fullscreen["Enter Fullscreen Mode"]
        Fullscreen --> Runner["Active Exam Session\n(Countdown Timer, Auto-Save Answers)"]
        Runner -->|Alt-Tab / Window Blur| Telemetry["Log Proctoring Incident\n('TAB_SWITCH', 'WINDOW_BLUR', 'ESC_PRESSED')"]
        Runner -->|Timer Expires or Submit| AutoSubmit["Auto-Finalize & Submit"]
    end
```

---

## 2. Core Functional Requirements

### A. Central Question Bank
* **Tagging & Difficulty:** Categorize questions by course, topic, tags, and difficulty (`EASY`, `MEDIUM`, `HARD`).
* **Supported Question Formats:**
  1. `MCQ_SINGLE`: Single-choice multiple choice question.
  2. `MCQ_MULTIPLE`: Multi-select multiple choice question with partial credit options.
  3. `TRUE_FALSE`: Binary boolean statement.
  4. `NUMERICAL_FILL`: Exact value or tolerance range matching.
  5. `DESCRIPTIVE`: Long-form code or conceptual essay (routed to manual grading queue).
* **Explanation Hints:** Optional post-submission explanations and learning resource references.

### B. Formative Quizzes (Lesson Level)
* Attached directly to sections/lessons as part of the course curriculum.
* Instant auto-grading for objective questions.
* Configurable retry policies (unlimited retries, highest score recorded, or single attempt).

### C. Formal Proctored Exams
* **Scheduling:** Instructors define `start_time`, `end_time`, `duration_minutes`, and `passing_score_percentage`.
* **Proctoring Environment:**
  * Requires browser fullscreen request before revealing questions.
  * Captures browser events via Javascript listeners: `visibilitychange`, `blur`, `fullscreenchange`.
  * Every exit logs an incident with timestamp:
    * `TAB_SWITCH`: Student switched browser tabs.
    * `WINDOW_BLUR`: Focus left the browser window.
    * `FULLSCREEN_EXIT`: Fullscreen was aborted.
  * Configurable violation threshold (e.g., 3 tab switches automatically flags the submission for instructor review).
* **Session Resilience & Auto-Save:**
  * Answers auto-save to backend every 30 seconds or on each option select.
  * Local recovery ensures connectivity blips do not cause data loss.
  * Server-side countdown timer auto-submits when time expires.

---

## 3. Data Model Architecture

```sql
-- 1. Question Bank
CREATE TABLE question_bank (
    id SERIAL PRIMARY KEY,
    instructor_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    course_id INTEGER REFERENCES courses(id) ON DELETE SET NULL,
    question_text TEXT NOT NULL,
    question_type VARCHAR(50) NOT NULL CHECK (question_type IN ('mcq_single', 'mcq_multiple', 'true_false', 'numerical', 'descriptive')),
    difficulty VARCHAR(20) NOT NULL DEFAULT 'medium' CHECK (difficulty IN ('easy', 'medium', 'hard')),
    points NUMERIC(5, 2) NOT NULL DEFAULT 1.00,
    explanation TEXT,
    created_at TIMESTAMP NOT NULL DEFAULT NOW()
);

CREATE TABLE question_options (
    id SERIAL PRIMARY KEY,
    question_id INTEGER NOT NULL REFERENCES question_bank(id) ON DELETE CASCADE,
    option_text TEXT NOT NULL,
    is_correct BOOLEAN NOT NULL DEFAULT FALSE,
    order_index INTEGER NOT NULL DEFAULT 1
);

-- 2. Formal Exams & Quizzes
CREATE TABLE exams (
    id SERIAL PRIMARY KEY,
    course_id INTEGER NOT NULL REFERENCES courses(id) ON DELETE CASCADE,
    title VARCHAR(255) NOT NULL,
    description TEXT,
    exam_type VARCHAR(50) NOT NULL DEFAULT 'quiz' CHECK (exam_type IN ('quiz', 'formal_exam')),
    duration_minutes INTEGER NOT NULL DEFAULT 60,
    passing_score NUMERIC(5, 2) NOT NULL DEFAULT 50.00,
    total_marks NUMERIC(6, 2) NOT NULL DEFAULT 100.00,
    start_time TIMESTAMP,
    end_time TIMESTAMP,
    shuffle_questions BOOLEAN NOT NULL DEFAULT TRUE,
    require_proctoring BOOLEAN NOT NULL DEFAULT FALSE,
    max_violations INTEGER NOT NULL DEFAULT 3,
    created_at TIMESTAMP NOT NULL DEFAULT NOW()
);

CREATE TABLE exam_questions (
    id SERIAL PRIMARY KEY,
    exam_id INTEGER NOT NULL REFERENCES exams(id) ON DELETE CASCADE,
    question_id INTEGER NOT NULL REFERENCES question_bank(id) ON DELETE CASCADE,
    order_index INTEGER NOT NULL DEFAULT 1,
    allocated_marks NUMERIC(5, 2) NOT NULL DEFAULT 1.00,
    UNIQUE (exam_id, question_id)
);

-- 3. Student Submissions & Proctoring Telemetry
CREATE TABLE exam_attempts (
    id SERIAL PRIMARY KEY,
    exam_id INTEGER NOT NULL REFERENCES exams(id) ON DELETE CASCADE,
    student_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    started_at TIMESTAMP NOT NULL DEFAULT NOW(),
    submitted_at TIMESTAMP,
    total_score NUMERIC(6, 2),
    status VARCHAR(50) NOT NULL DEFAULT 'in_progress' CHECK (status IN ('in_progress', 'submitted', 'evaluated', 'flagged_for_review')),
    violation_count INTEGER NOT NULL DEFAULT 0,
    UNIQUE (exam_id, student_id, started_at)
);

CREATE TABLE exam_answers (
    id SERIAL PRIMARY KEY,
    attempt_id INTEGER NOT NULL REFERENCES exam_attempts(id) ON DELETE CASCADE,
    question_id INTEGER NOT NULL REFERENCES question_bank(id) ON DELETE CASCADE,
    selected_option_id INTEGER REFERENCES question_options(id),
    text_response TEXT,
    awarded_marks NUMERIC(5, 2),
    is_auto_graded BOOLEAN NOT NULL DEFAULT FALSE,
    instructor_feedback TEXT
);

CREATE TABLE proctoring_incidents (
    id SERIAL PRIMARY KEY,
    attempt_id INTEGER NOT NULL REFERENCES exam_attempts(id) ON DELETE CASCADE,
    incident_type VARCHAR(50) NOT NULL CHECK (incident_type IN ('tab_switch', 'window_blur', 'fullscreen_exit', 'suspicious_shortcut')),
    occurred_at TIMESTAMP NOT NULL DEFAULT NOW(),
    details TEXT
);
```

---

## 4. Key Endpoints

| Method | Endpoint | Role | Description |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/instructor/questions` | Instructor | Create question in question bank |
| `GET` | `/api/instructor/questions?course=&difficulty=` | Instructor | Filter questions bank |
| `POST` | `/api/instructor/exams` | Instructor | Create exam / quiz configuration |
| `POST` | `/api/instructor/exams/{id}/questions` | Instructor | Link questions from bank to exam |
| `POST` | `/api/student/exams/{id}/start` | Student | Start exam attempt (begins timer) |
| `POST` | `/api/student/exams/{attemptId}/answer` | Student | Auto-save answer to single question |
| `POST` | `/api/student/exams/{attemptId}/telemetry` | Student | Log proctoring incident (`TAB_SWITCH`) |
| `POST` | `/api/student/exams/{attemptId}/submit` | Student | Finalize exam submission |
| `GET` | `/api/student/exams/{attemptId}/result` | Student | View score and breakdown (if released) |

