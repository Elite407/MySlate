# MySlate — Comprehensive Documentation Index

Welcome to the centralized documentation hub for **MySlate**, an enterprise-grade Online Learning Platform built with Spring Boot 3.3.4 (Java 21), React 19 + Vite, and Neon Serverless PostgreSQL.

---

## 📁 Documentation Architecture

```
Documentation/
├── README.md                                   # This master index
│
├── features/                                   # Unified feature specifications (replaces legacy person splits)
│   ├── 01-curriculum-and-content.md            # Hierarchical curriculum, video streaming, captions, materials
│   ├── 02-assessments-and-exams.md             # Question bank, quizzes, formal proctored exams, telemetry
│   ├── 03-evaluation-and-grading.md            # Grading queue, rubrics, question disputes, certificates
│   ├── 04-engagement-and-analytics.md          # Notifications, announcements, discussion forums, student rosters
│   ├── 05-admin-governance.md                  # User directory, instructor approvals, course quality gate
│   └── 06-ai-rag-tutor.md                      # pgvector semantic transcript search, timestamp jump links
│
├── specifications/                             # Formal system requirements & SRS
│   ├── functional-requirements.md              # Complete list of FRs across Student, Instructor, Admin
│   ├── non-functional-requirements.md          # Performance, security, accessibility (NFRs)
│   ├── user-stories.md                         # Agile user stories with acceptance criteria
│   ├── epics.md                                # Platform epics breakdown
│   ├── epic-conflicts.md                       # Historical epic boundary & overlap resolution
│   ├── frontend-srs.txt                        # Software requirements specification for frontend UI
│   └── requirements-spec.pdf                   # Official compiled SRS document
│
├── architecture/                               # Technical & system architecture
│   ├── theoretical-foundations.md              # Deep theoretical guide, design patterns, ACID transactions
│   ├── role-based-functionality-matrix.md      # Matrix linking each role to controllers, services, and UI
│   ├── codebase-functionality-review.md        # Complete implementation audit and clickable file links
│   ├── database-architecture.md                # Schema documentation, tables, constraints, relations
│   ├── RELATIONAL_SCHEMA.svg                   # Full relational schema diagram (vector)
│   ├── RELATIONAL_SCHEMA.jpg                   # Full relational schema diagram (raster)
│   ├── why-spring-boot-for-ai-rag.md           # Rationale: Enterprise Java 21 vs. script-based backends
│   └── deployment-platform-comparison.md       # Cloud deployment trade-offs (Neon, GHCR, Render, AWS)
│
├── plans/                                      # Tactical engineering & implementation plans
│   ├── phase1-user-management-and-approvals.md # Admin governance implementation plan
│   └── phase2-course-governance.md             # Course review and quality gate implementation plan
│
├── testing-and-performance/                    # Test coverage & performance engineering
│   ├── 01-unit-and-integration-coverage.md     # JaCoCo test execution & 94% code coverage metrics (541 tests)
│   ├── 02-api-latency-benchmarking.md          # P50, P90, P95, P99 latency distribution & SLO targets
│   ├── 03-hikaricp-pool-tuning-and-benchmarking.md # HikariCP pool sizing, Neon SSL tuning & saturation stress
│   ├── 04-database-and-query-performance.md    # N+1 query prevention, indexes, and EXPLAIN profiling
│   ├── NFR_Test_Report.md                      # Non-functional requirement test execution report & proof
│   ├── GUI_Testing_Report.md                   # End-to-end desktop & mobile GUI verification report
│   └── nfr-screenshots/                        # Captured terminal outputs for Java/Python NFR test suites
│
├── guides-and-reports/                         # Audit reports, theory & playbooks
│   ├── project-theory-guide.md                 # Theoretical concepts quick-reference
│   ├── repo-comparison-analysis.md             # Comparative analysis against production LMSs
│   ├── resume-metrics-playbook.md              # Engineering metrics, numbers, and impact highlights
│   └── claude-pro-action-playbook.md           # AI assistant engineering workflow guidelines
│
├── archive/                                    # Historical reference & preserved group project specs
│   └── legacy-group-specs/                     # Preserved group project documents (local archive)
│       ├── Person1_Course_Quiz_Grading.md
│       ├── Person2_Content_Exam_Corrections.md
│       ├── Person2_Implementation_Plan.md
│       ├── Person3_Engagement_Analytics_Finance_AI.md
│       ├── IT314_Lab_Assignment_6_Content (1).md
│       ├── IT314_Lab6_Detailed_Activity_Diagram_AI_Online_Learning_Portal.docx
│       └── Online_Learning_Platform_User_Stories.xlsx
│
└── images/                                     # Visual architecture diagrams and test coverage graphs
    └── jacoco-coverage/
```

---

## 🎯 Quick Navigation by Role & Capability

| Subsystem | Master Spec | Active Implementation |
| :--- | :--- | :--- |
| **Course & Curriculum** | [`01-curriculum-and-content.md`](file:///d:/Project/MySlate/Documentation/features/01-curriculum-and-content.md) | `CourseCatalogService`, `InstructorCourseService`, `CourseModal.jsx` |
| **Assessments & Exams** | [`02-assessments-and-exams.md`](file:///d:/Project/MySlate/Documentation/features/02-assessments-and-exams.md) | Question model, quiz runner, proctoring listeners |
| **Grading & Disputes** | [`03-evaluation-and-grading.md`](file:///d:/Project/MySlate/Documentation/features/03-evaluation-and-grading.md) | Evaluation queues, score versioning, verifiable certificates |
| **Engagement & Alerts**| [`04-engagement-and-analytics.md`](file:///d:/Project/MySlate/Documentation/features/04-engagement-and-analytics.md) | Notification drawer, discussion threads, student rosters |
| **Admin Governance**   | [`05-admin-governance.md`](file:///d:/Project/MySlate/Documentation/features/05-admin-governance.md) | `AdminController`, `AdminDashboard.jsx`, user suspensions |
| **AI RAG Assistant**   | [`06-ai-rag-tutor.md`](file:///d:/Project/MySlate/Documentation/features/06-ai-rag-tutor.md) | `pgvector` schema design, transcript chunking, video jump links |

