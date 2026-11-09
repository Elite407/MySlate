# 03. Evaluation, Question Disputes & Certificates Specification

**Subsystem:** MySlate Evaluation & Certification Subsystem  
**Target Roles:** Instructor (`ROLE_INSTRUCTOR`), Student (`ROLE_STUDENT`), Admin (`ROLE_ADMIN`)  
**Status:** Unified Specification (consolidates legacy Person 1 & Person 2 grading/dispute FRs)

---

## 1. Overview & Vision

High-quality education requires fair evaluation, constructive feedback, transparent resolution when students question a grade, and credible proof of completion.

MySlate combines:
1. **Automated & Manual Hybrid Grading:** Immediate scoring for objective MCQs, with descriptive and coding questions funneled into an intuitive instructor review queue.
2. **Student Question Dispute Workflow:** Transparent mechanism for students to challenge questions or ambiguous answer keys with formal audit trails.
3. **Verifiable Dynamic Certificates:** Cryptographically verifiable PDF certificates issued upon course completion.

```mermaid
sequenceDiagram
    autonumber
    actor S as Student
    actor I as Instructor
    participant API as Backend Services
    participant DB as Neon Database

    S->>API: Submits Exam Attempt
    API->>API: Auto-Grades Objective MCQs
    alt Exam has Descriptive Questions
        API->>DB: Set Attempt Status = 'pending_manual_grading'
        I->>API: Views Grading Queue
        I->>API: Awards Marks + Rubric Notes for Essay
        API->>DB: Save Grade & Mark Status = 'evaluated'
    end
    API->>S: Releases Final Scores & Feedback
    opt Student disputes question answer
        S->>API: POST /disputes (Question ID, reason, evidence)
        API->>I: Notify Instructor of Dispute
        I->>API: Accepts Dispute (Adjusts score) OR Rejects with Explanation
        API->>DB: Version New Score (Audit History) & Notify Student
    end
    opt Student completes course criteria
        API->>API: Validate 100% Lectures + Passing Exam Score
        API->>DB: Issue Certificate with SHA-256 Hash
        API->>S: Download PDF & Public Verification Link
    end
```

---

## 2. Core Functional Requirements

### A. Instructor Grading Queue & Rubrics
* **Queue Filtering:** Filter by course, exam, pending review, graded, and proctoring-flagged submissions.
* **Side-by-Side Review UI:** Displays the question, rubric guidelines, model answer, and student's submitted text.
* **Per-Question Scoring:** Instructors award marks between `0.00` and `max_points` with line-item comments.
* **Bulk Release:** Instructor can evaluate incrementally and release all grades simultaneously to avoid student anxiety.

### B. Score Versioning & Audit Logs
* Whenever an instructor modifies a previously awarded score, a new version snapshot is recorded with:
  * Previous score vs. New score.
  * Reason for modification.
  * Modifying instructor ID and timestamp.

### C. Student Question Dispute Resolution
* **Dispute Window:** Students can raise disputes within a configurable timeframe (e.g., 7 days post-result publication).
* **Dispute Submission:** Student specifies the exact question, selects dispute reason (`AMBIGUOUS_QUESTION`, `WRONG_ANSWER_KEY`, `HARSH_EVALUATION`), and provides supporting justification.
* **Instructor Resolution Options:**
  1. `ACCEPT_INDIVIDUAL`: Adjusts the specific student's score.
  2. `ACCEPT_ALL_STUDENTS`: Flags the answer key as erroneous and triggers automated mass recalculation across all students who took that exam.
  3. `REJECT`: Rejects the dispute with mandatory explanatory comments.

### D. Verifiable Completion Certificates
* **Eligibility Rules:**
  * 100% lecture completion tracked in `lecture_progress`.
  * Passing grade (e.g. >= 50%) on all required course exams.
* **Certificate Artifact:**
  * Generates a tamper-proof PDF with student name, course title, completion date, and instructor signature.
  * Unique Certificate Verification ID (`CERT-XXXX-XXXX`) backed by SHA-256 hash.
  * Public verification page `/verify/{certificateId}` accessible without authentication.

---

## 3. Data Model Architecture

```sql
-- 1. Question Disputes
CREATE TABLE question_disputes (
    id SERIAL PRIMARY KEY,
    attempt_id INTEGER NOT NULL REFERENCES exam_attempts(id) ON DELETE CASCADE,
    question_id INTEGER NOT NULL REFERENCES question_bank(id) ON DELETE CASCADE,
    student_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    reason_category VARCHAR(50) NOT NULL CHECK (reason_category IN ('ambiguous_question', 'wrong_answer_key', 'harsh_evaluation', 'other')),
    student_comment TEXT NOT NULL,
    status VARCHAR(50) NOT NULL DEFAULT 'pending' CHECK (status IN ('pending', 'under_review', 'resolved_accepted', 'resolved_rejected')),
    instructor_resolution_comment TEXT,
    resolved_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL DEFAULT NOW()
);

-- 2. Score History / Audit Trail
CREATE TABLE score_audit_logs (
    id SERIAL PRIMARY KEY,
    attempt_id INTEGER NOT NULL REFERENCES exam_attempts(id) ON DELETE CASCADE,
    modifier_user_id INTEGER NOT NULL REFERENCES users(id),
    previous_score NUMERIC(6, 2) NOT NULL,
    new_score NUMERIC(6, 2) NOT NULL,
    change_reason TEXT NOT NULL,
    recorded_at TIMESTAMP NOT NULL DEFAULT NOW()
);

-- 3. Verifiable Certificates
CREATE TABLE certificates (
    id SERIAL PRIMARY KEY,
    certificate_code VARCHAR(100) UNIQUE NOT NULL,
    student_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    course_id INTEGER NOT NULL REFERENCES courses(id) ON DELETE CASCADE,
    issue_date TIMESTAMP NOT NULL DEFAULT NOW(),
    verification_hash VARCHAR(64) NOT NULL,
    pdf_url VARCHAR(500),
    UNIQUE (student_id, course_id)
);
```

---

## 4. Key Endpoints

| Method | Endpoint | Role | Description |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/instructor/grading-queue?courseId=` | Instructor | List pending exam attempts needing evaluation |
| `POST` | `/api/instructor/attempts/{id}/grade` | Instructor | Submit manual evaluation scores & feedback |
| `POST` | `/api/instructor/exams/{id}/release-grades`| Instructor | Make exam scores visible to students |
| `POST` | `/api/student/attempts/{id}/dispute` | Student | Submit dispute on specific question |
| `GET` | `/api/instructor/courses/{id}/disputes` | Instructor | View all raised disputes for course |
| `PUT` | `/api/instructor/disputes/{id}/resolve` | Instructor | Accept or reject dispute with comment |
| `GET` | `/api/student/certificates/course/{id}` | Student | Check certificate eligibility and claim |
| `GET` | `/api/public/verify/{certificateCode}` | Public | Public certificate authenticity verification |

