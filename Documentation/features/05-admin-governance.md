# 05. Platform Administration & Governance Specification

**Subsystem:** MySlate Administration & Quality Gate Engine  
**Target Roles:** Administrator (`ROLE_ADMIN`)  
**Status:** Unified Specification & Implemented Baseline

---

## 1. Overview & Vision

The MySlate platform governance architecture ensures educational quality, trust, and platform safety. Administrators maintain full oversight over users, instructor vetting, and course quality before any course is made accessible to the public.

```mermaid
stateDiagram-v2
    [*] --> InstructorRegistered: User Registers as Instructor
    InstructorRegistered --> PendingReview: Account created with approval_status = 'pending'
    
    state AdminGovernanceQueue {
        PendingReview --> Approved: Admin Reviews & Approves (Can now create courses)
        PendingReview --> Rejected: Admin Rejects (Blocked from authoring)
    }

    state CourseGovernanceQueue {
        Draft: Instructor creates Course & Lectures
        Draft --> Submitted: Instructor submits for review
        Submitted --> Published: Admin approves course to live catalog
        Submitted --> RejectedCourse: Admin rejects course with remediation feedback
        RejectedCourse --> Draft: Instructor edits & re-submits
    }
```

---

## 2. Core Functional Requirements

### A. User Directory & Security Administration
* **Master User Directory:** Paginated listing of all platform accounts with search by name/email and filters by role (`student`, `instructor`, `admin`) and status (`active`, `suspended`, `pending`).
* **Account Suspension:** Instant suspension toggle for malicious accounts. Suspended accounts are immediately blocked at the Spring Security JWT filter (`AccountStatusException`).
* **Account Deletion:** Administrative hard delete with cascading cleanup across child tables.

### B. Instructor Verification Queue
* **Quality Gate:** Newly registered instructors cannot publish courses until credentials and qualifications are reviewed.
* **Review Workflow:** Admin inspects declared expertise, qualifications, bio, and uploaded credential documents.
* **Decisions:** Single-click `Approve` (activates course-creation privileges) or `Reject` (with optional reason).

### C. Course Quality Bar & Review Queue
* **Review Queue:** Lists all courses transitioning from `DRAFT` to `PENDING_REVIEW`.
* **Deep Inspection:** Admins preview full course syllabus, video URLs, and supplementary materials.
* **Publication Decisions:**
  * `Approve / Publish`: Sets status to `PUBLISHED`, making the course searchable in the public catalog.
  * `Reject`: Sets status back to `DRAFT` or `REJECTED` and requires instructor feedback.
  * `Emergency Unpublish`: Can unpublish active courses immediately if copyright or policy issues arise.

---

## 3. Data Model Architecture

The governance layer leverages the core tables with specific validation checks:

```sql
-- Enforced via users table
ALTER TABLE users ADD COLUMN IF NOT EXISTS approval_status VARCHAR(50) NOT NULL DEFAULT 'approved' 
    CHECK (approval_status IN ('pending', 'approved', 'rejected'));
ALTER TABLE users ADD COLUMN IF NOT EXISTS is_suspended BOOLEAN NOT NULL DEFAULT FALSE;

-- Enforced via courses table
ALTER TABLE courses ADD CONSTRAINT chk_courses_status 
    CHECK (status IN ('draft', 'pending_review', 'published', 'archived'));
```

---

## 4. Key Endpoints

| Method | Endpoint | Role | Description |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/admin/users?page=&size=&role=&search=` | Admin | Master paginated user directory |
| `PUT` | `/api/admin/users/{id}/suspend` | Admin | Suspend user account |
| `PUT` | `/api/admin/users/{id}/activate` | Admin | Re-activate suspended account |
| `DELETE`| `/api/admin/users/{id}` | Admin | Permanently delete user |
| `GET` | `/api/admin/instructors/pending` | Admin | List pending instructor applications |
| `PUT` | `/api/admin/instructors/{id}/approve` | Admin | Approve instructor credentials |
| `PUT` | `/api/admin/instructors/{id}/reject` | Admin | Reject instructor credentials |
| `GET` | `/api/admin/courses/pending` | Admin | List courses pending review |
| `PUT` | `/api/admin/courses/{id}/approve` | Admin | Publish course to catalog |
| `PUT` | `/api/admin/courses/{id}/reject` | Admin | Reject course submission with feedback |
| `PUT` | `/api/admin/courses/{id}/unpublish` | Admin | Unpublish an active course |

