# 01. Course Curriculum & Content Management Specification

**Subsystem:** MySlate Course & Curriculum Engine  
**Target Roles:** Instructor (`ROLE_INSTRUCTOR`), Student (`ROLE_STUDENT`), Admin (`ROLE_ADMIN`)  
**Status:** Unified Specification (consolidates legacy Person 1 & Person 2 content FRs)

---

## 1. Overview & Vision

In MySlate, course content is not limited to flat video lists. The curriculum engine provides a full hierarchical course structure allowing instructors to organize knowledge logically and students to navigate seamlessly. Content includes video lectures, supplementary documents, interactive quizzes, and downloadable resources with strict access control and intellectual property safeguards.

```mermaid
graph TD
    Course["Course (Title, Category, Thumbnail, Status)"]
    Course --> Module1["Module 1: Foundations"]
    Course --> Module2["Module 2: Advanced Topics"]
    
    Module1 --> Section1["Section 1.1: Core Concepts"]
    Section1 --> Lesson1["Lesson 1: Video Lecture (YouTube / HLS)"]
    Section1 --> Lesson2["Lesson 2: Supplementary Material (PDF/Notes)"]
    Section1 --> Lesson3["Lesson 3: Knowledge Check Quiz"]
    
    Lesson1 --> Transcripts["Searchable Transcripts & Captions (.vtt)"]
    Lesson2 --> Access["View-Only vs Downloadable Permissions"]
```

---

## 2. Core Functional Requirements

### A. Hierarchical Course Builder
* **Course Hierarchy:** `Course` → `Module` → `Section` → `Lesson`.
* **Ordering & Reordering:** Every level supports explicit `order_index` sorting with drag-and-drop support.
* **Lesson Types:**
  * `VIDEO`: Streamed lectures (sanitized YouTube embeds or uploaded direct video renditions).
  * `MATERIAL`: Reading documents, slide decks, PDFs, reference links.
  * `QUIZ`: Formative knowledge check attached to the curriculum.
  * `ASSIGNMENT`: Practical exercises with submission deadlines.
* **Drafting & Lifecycle:**
  * Course statuses: `DRAFT`, `PENDING_REVIEW`, `PUBLISHED`, `ARCHIVED`.
  * Auto-saving during drafting; publish validation checks that at least one module and published lesson exists.

### B. Video Delivery & Transcripts
* **Dual Video Source Architecture:**
  1. **YouTube Integration:** Sanitizes `watch?v=`, `youtu.be/`, and `/embed/` links via [`YoutubeUtil.java`](file:///d:/Project/MySlate/backend/src/main/java/com/olp/util/YoutubeUtil.java).
  2. **Direct Video Pipeline (Future-Ready):** Chunked resumable uploads to cloud storage (S3/GCS/MinIO) with transcoding status tracking (`UPLOADED`, `PROCESSING`, `READY`, `FAILED`).
* **Captions & Transcript Search:**
  * Support uploading VTT/SRT closed captions per language.
  * Extracted transcripts are indexed for in-video timestamp search and feed directly into the **RAG AI Tutor** for semantic question answering.

### C. Supplementary Learning Materials
* **File Uploads:** Support PDF, slides, and notes attachments.
* **Access Control:**
  * Instructors can toggle `is_downloadable: true | false`.
  * If `false`, served strictly via an embedded in-browser viewer without exposing raw public download URLs.
  * Only students with active `Enrollment` records can access materials.

### D. Content Ownership & Copyright Declaration
* **Ownership Checkpoint:** Before submitting a course for review, instructors must check and submit a digital declaration asserting copyright ownership or proper licensing.
* **Audit Trail:** Timestamp, user ID, and declaration text stored permanently for legal compliance.
* **Takedown Workflow:** Administrators can flag content for copyright infringement; instructors receive immediate notification and can replace or archive the affected lecture.

---

## 3. Data Model Architecture

```sql
-- Course Structure Hierarchy
CREATE TABLE modules (
    id SERIAL PRIMARY KEY,
    course_id INTEGER NOT NULL REFERENCES courses(id) ON DELETE CASCADE,
    title VARCHAR(255) NOT NULL,
    description TEXT,
    order_index INTEGER NOT NULL DEFAULT 1,
    created_at TIMESTAMP NOT NULL DEFAULT NOW()
);

CREATE TABLE sections (
    id SERIAL PRIMARY KEY,
    module_id INTEGER NOT NULL REFERENCES modules(id) ON DELETE CASCADE,
    title VARCHAR(255) NOT NULL,
    order_index INTEGER NOT NULL DEFAULT 1,
    created_at TIMESTAMP NOT NULL DEFAULT NOW()
);

CREATE TABLE lessons (
    id SERIAL PRIMARY KEY,
    section_id INTEGER NOT NULL REFERENCES sections(id) ON DELETE CASCADE,
    title VARCHAR(255) NOT NULL,
    lesson_type VARCHAR(50) NOT NULL CHECK (lesson_type IN ('video', 'material', 'quiz', 'assignment')),
    duration_seconds INTEGER DEFAULT 0,
    order_index INTEGER NOT NULL DEFAULT 1,
    is_preview BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP NOT NULL DEFAULT NOW()
);

-- Content Attachments
CREATE TABLE lesson_materials (
    id SERIAL PRIMARY KEY,
    lesson_id INTEGER NOT NULL REFERENCES lessons(id) ON DELETE CASCADE,
    file_name VARCHAR(255) NOT NULL,
    file_url VARCHAR(500) NOT NULL,
    file_type VARCHAR(100),
    file_size_bytes BIGINT,
    is_downloadable BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP NOT NULL DEFAULT NOW()
);

CREATE TABLE lesson_transcripts (
    id SERIAL PRIMARY KEY,
    lesson_id INTEGER NOT NULL REFERENCES lessons(id) ON DELETE CASCADE,
    language_code VARCHAR(10) NOT NULL DEFAULT 'en',
    vtt_content TEXT,
    plain_text TEXT,
    created_at TIMESTAMP NOT NULL DEFAULT NOW()
);
```

---

## 4. API Endpoints

| Method | Endpoint | Role | Description |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/instructor/courses/{id}/modules` | Instructor | Create course module |
| `PUT` | `/api/instructor/modules/{id}` | Instructor | Update module details |
| `POST` | `/api/instructor/modules/{id}/sections` | Instructor | Create section within module |
| `POST` | `/api/instructor/sections/{id}/lessons` | Instructor | Create lesson (video/material/quiz) |
| `PATCH` | `/api/instructor/courses/{id}/reorder` | Instructor | Bulk reorder modules/sections/lessons |
| `POST` | `/api/instructor/lessons/{id}/material` | Instructor | Upload supplementary material |
| `PATCH` | `/api/instructor/materials/{id}/permission` | Instructor | Toggle downloadable flag |
| `GET` | `/api/courses/{id}/curriculum` | Public/Student | Fetch full hierarchical curriculum tree |
| `GET` | `/api/courses/{id}/lessons/{lid}/content` | Student | Stream video / view material (gated by enrollment) |

