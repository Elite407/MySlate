# 04. Student Engagement, Notifications & Analytics Specification

**Subsystem:** MySlate Engagement & Analytics Engine  
**Target Roles:** Instructor (`ROLE_INSTRUCTOR`), Student (`ROLE_STUDENT`), Admin (`ROLE_ADMIN`)  
**Status:** Unified Specification (consolidates legacy Person 3 engagement, notifications, and analytics FRs)

---

## 1. Overview & Vision

High course completion rates require dynamic engagement, proactive communication, and actionable insights.

The Engagement & Analytics subsystem powers:
1. **Multi-Channel Notification Gateway:** Real-time in-app alerts and notifications for deadlines, newly released lectures, and exam grades.
2. **Interactive Course Discussions & Announcements:** Per-course broadcast announcements and threaded community Q&A forums.
3. **Actionable Instructor Analytics:** Real-time visibility into student rosters, completion funnels, drop-off points, and engagement velocity.

```mermaid
flowchart LR
    subgraph "Triggers"
        NewLecture["New Lecture Released"]
        ExamDue["Exam Approaching (24h)"]
        GradeOut["Exam Graded"]
        Dispute["Dispute Resolved"]
    end

    subgraph "Notification Engine"
        Router["Notification Service\n(De-duplication, Rate Limiting)"]
        NewLecture --> Router
        ExamDue --> Router
        GradeOut --> Router
        Dispute --> Router
    end

    subgraph "Delivery"
        InApp["In-App Notification Drawer\n(Unread Badge, Clickable Action)"]
        Email["Email Digest / Direct Mail"]
        Router --> InApp
        Router --> Email
    end
```

---

## 2. Core Functional Requirements

### A. Notification Engine
* **In-App Notification Drawer:** Real-time unread count indicator in the top navbar; interactive dropdown listing recent notifications with read/unread toggles.
* **Automated System Events:**
  * `CONTENT_RELEASE`: New module or lecture published.
  * `EXAM_SCHEDULED`: New formal exam date announced.
  * `EXAM_EVALUATED`: Grades published for an exam attempt.
  * `DISPUTE_STATUS`: Update on student's submitted grade dispute.
* **Manual Announcements:** Instructors can compose course-wide broadcast announcements.

### B. Course Discussions & Moderation
* **Threaded Q&A per Lecture/Course:** Students can post questions anchored to a specific lecture or general course topic.
* **Instructor Answers & Pinned Responses:** Instructors can reply, mark answers as "Official Instructor Answer", or pin helpful student responses to the top.
* **Moderation & Flagging:** Instructors can edit, hide, or delete inappropriate comments within their courses, with an audit log of moderation actions.

### C. Instructor Roster & Analytics
* **Enrolled Student Roster:** Searchable and paginated directory of all students enrolled in a course, showing enrollment date, overall completion percentage, last activity date, and exam scores.
* **Course Performance Metrics:**
  * Total enrollments and enrollment trend over time (daily/weekly/monthly).
  * Video completion drop-off heatmap (which lectures students re-watch or abandon).
  * Average exam pass rate and grade distribution histogram.

---

## 3. Data Model Architecture

```sql
-- 1. Notifications
CREATE TABLE notifications (
    id SERIAL PRIMARY KEY,
    user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    title VARCHAR(255) NOT NULL,
    message TEXT NOT NULL,
    notification_type VARCHAR(50) NOT NULL CHECK (notification_type IN ('content_release', 'exam_scheduled', 'exam_graded', 'dispute_update', 'announcement', 'system')),
    target_url VARCHAR(500),
    is_read BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP NOT NULL DEFAULT NOW()
);

-- 2. Announcements
CREATE TABLE course_announcements (
    id SERIAL PRIMARY KEY,
    course_id INTEGER NOT NULL REFERENCES courses(id) ON DELETE CASCADE,
    instructor_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    title VARCHAR(255) NOT NULL,
    content TEXT NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT NOW()
);

-- 3. Course Discussion Threads
CREATE TABLE discussion_threads (
    id SERIAL PRIMARY KEY,
    course_id INTEGER NOT NULL REFERENCES courses(id) ON DELETE CASCADE,
    lecture_id INTEGER REFERENCES lectures(id) ON DELETE CASCADE,
    user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    title VARCHAR(255) NOT NULL,
    content TEXT NOT NULL,
    is_pinned BOOLEAN NOT NULL DEFAULT FALSE,
    is_hidden BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP NOT NULL DEFAULT NOW()
);

CREATE TABLE discussion_replies (
    id SERIAL PRIMARY KEY,
    thread_id INTEGER NOT NULL REFERENCES discussion_threads(id) ON DELETE CASCADE,
    user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    content TEXT NOT NULL,
    is_official_answer BOOLEAN NOT NULL DEFAULT FALSE,
    is_hidden BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP NOT NULL DEFAULT NOW()
);
```

---

## 4. Key Endpoints

| Method | Endpoint | Role | Description |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/notifications` | Authenticated | List unread and recent user notifications |
| `PATCH`| `/api/notifications/{id}/read` | Authenticated | Mark notification as read |
| `PATCH`| `/api/notifications/read-all` | Authenticated | Mark all notifications read |
| `POST` | `/api/instructor/courses/{id}/announcements` | Instructor | Broadcast announcement to enrolled students |
| `GET` | `/api/courses/{id}/discussions` | Enrolled | List course discussion threads |
| `POST` | `/api/courses/{id}/discussions` | Enrolled | Post new discussion thread |
| `POST` | `/api/discussions/{threadId}/replies` | Enrolled | Post reply to discussion thread |
| `GET` | `/api/instructor/courses/{id}/students` | Instructor | View course roster with progress & grades |
| `GET` | `/api/instructor/courses/{id}/analytics` | Instructor | Aggregated completion & enrollment metrics |

