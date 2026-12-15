# 06. Contextual RAG AI Teaching Assistant Specification

**Subsystem:** MySlate AI Learning Assistant  
**Target Roles:** Student (`ROLE_STUDENT`), Instructor (`ROLE_INSTRUCTOR`)  
**Status:** Architecture Ready & Design Specification

---

## 1. Overview & Vision

The MySlate RAG (Retrieval-Augmented Generation) AI Assistant is an interactive, course-grounded tutor embedded directly inside the lecture player.

Instead of answering questions with hallucinated generic web knowledge, the assistant searches the **exact lecture transcripts, course materials, and instructor notes** of the enrolled course. When it responds, it provides:
1. **Clear, grounded conceptual explanations.**
2. **Exact timestamp citation links** (e.g. *"Covered at 14:22 in Lecture 3"*) that jump the video player straight to that moment when clicked.

```mermaid
sequenceDiagram
    autonumber
    actor S as Student
    participant UI as Course Player UI
    participant Backend as Spring Boot RAG Gateway
    participant DB as Neon PostgreSQL (pgvector)
    participant LLM as Cloud LLM (Gemini API)

    Note over S,UI: Student asks: "Why do we use ACID transactions here?"
    UI->>Backend: POST /api/courses/{id}/ai/chat (query, currentLectureId)
    Backend->>LLM: Generate Vector Embedding for Query
    Backend->>DB: Cosine Similarity Search (query_vector <=> transcript_vector)
    DB-->>Backend: Top-K Matching Transcript Chunks with Timestamps
    Backend->>LLM: Prompt = [Course Context + Transcript Chunks + Student Query]
    LLM-->>Backend: Grounded Answer with [MM:SS] Citation Anchors
    Backend-->>UI: Answer payload with clickable timestamp chips
    S->>UI: Clicks "14:22" Chip -> Player seeks immediately to 14:22
```

---

## 2. Core Functional Requirements

### A. Document Chunking & Embedding Pipeline
* **Chunking Strategy:** Video transcripts and reading documents are split into overlapping chunks (e.g., 500 tokens with 50-token overlap) to preserve semantic continuity.
* **Metadata Attachment:** Every chunk records `course_id`, `lecture_id`, `start_time_seconds`, and `end_time_seconds`.
* **Database Vector Indexing:** Stored in Neon PostgreSQL using `pgvector` with HNSW (`hierarchical navigable small world`) indexing for sub-50ms cosine similarity searches (`vector_cosine_ops`).

### B. In-Player AI Chat Drawer
* Accessible as a sliding side-drawer alongside the video streaming playlist.
* Remembers conversation history within the current session.
* Restricts retrieval strictly to the student's enrolled course (`course_id` isolation), ensuring zero data leakage between different instructors' courses.

### C. Clickable Timestamp Navigation
* Assistant output formats video references as markdown tokens: `[14:22](#seek=862)`.
* React UI renders these tokens as interactive blue pill buttons that immediately invoke the video player's `playerRef.current.seekTo(seconds)`.

---

## 3. Data Model Architecture

```sql
-- Enable pgvector in Neon
CREATE EXTENSION IF NOT EXISTS vector;

-- Vector Store for Course Content & Transcripts
CREATE TABLE course_content_embeddings (
    id SERIAL PRIMARY KEY,
    course_id INTEGER NOT NULL REFERENCES courses(id) ON DELETE CASCADE,
    lecture_id INTEGER REFERENCES lectures(id) ON DELETE CASCADE,
    chunk_text TEXT NOT NULL,
    start_time_seconds INTEGER,
    end_time_seconds INTEGER,
    token_count INTEGER,
    embedding vector(768), -- Dimension sized to embedding model (e.g., text-embedding-004)
    created_at TIMESTAMP NOT NULL DEFAULT NOW()
);

-- Fast Approximate Nearest Neighbor Index
CREATE INDEX idx_content_embeddings_vector 
    ON course_content_embeddings 
    USING hnsw (embedding vector_cosine_ops);

-- Chat Conversation Sessions
CREATE TABLE ai_chat_sessions (
    id SERIAL PRIMARY KEY,
    student_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    course_id INTEGER NOT NULL REFERENCES courses(id) ON DELETE CASCADE,
    title VARCHAR(255) DEFAULT 'New AI Session',
    created_at TIMESTAMP NOT NULL DEFAULT NOW()
);

CREATE TABLE ai_chat_messages (
    id SERIAL PRIMARY KEY,
    session_id INTEGER NOT NULL REFERENCES ai_chat_sessions(id) ON DELETE CASCADE,
    sender_role VARCHAR(20) NOT NULL CHECK (sender_role IN ('user', 'assistant')),
    content TEXT NOT NULL,
    cited_timestamp_seconds INTEGER,
    created_at TIMESTAMP NOT NULL DEFAULT NOW()
);
```

---

## 4. Key Endpoints

| Method | Endpoint | Role | Description |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/instructor/lectures/{id}/index-transcript` | Instructor | Trigger transcript chunking & embedding |
| `POST` | `/api/courses/{id}/ai/chat` | Enrolled Student | Ask AI question with RAG similarity retrieval |
| `GET` | `/api/courses/{id}/ai/history` | Enrolled Student | Retrieve past chat conversation turns |
| `DELETE`| `/api/courses/{id}/ai/history` | Enrolled Student | Clear AI conversation history |

