-- ============================================================
-- Online Learning Platform — Sprint 1 Seed Data
-- Run AFTER 01-schema.sql and 02-indexes.sql
-- ============================================================

-- Clear existing data (safe to re-run)
DELETE FROM quiz_attempt_answers;
DELETE FROM quiz_attempts;
DELETE FROM quiz_questions;
DELETE FROM questions;
DELETE FROM quizzes;
DELETE FROM course_association_requests;
DELETE FROM lessons;
DELETE FROM course_sections;
DELETE FROM course_modules;
DELETE FROM course_prerequisites;
DELETE FROM course_instructors;
DELETE FROM instructor_upload_history;
DELETE FROM instructor_credentials;
DELETE FROM enrollments;
DELETE FROM lectures;
DELETE FROM courses;
DELETE FROM users;

-- Reset sequences so IDs start from 1
ALTER SEQUENCE users_id_seq RESTART WITH 1;
ALTER SEQUENCE courses_id_seq RESTART WITH 1;
ALTER SEQUENCE lectures_id_seq RESTART WITH 1;
ALTER SEQUENCE enrollments_id_seq RESTART WITH 1;
ALTER SEQUENCE course_modules_id_seq RESTART WITH 1;
ALTER SEQUENCE course_sections_id_seq RESTART WITH 1;
ALTER SEQUENCE lessons_id_seq RESTART WITH 1;
ALTER SEQUENCE course_association_requests_id_seq RESTART WITH 1;
ALTER SEQUENCE quizzes_id_seq RESTART WITH 1;
ALTER SEQUENCE questions_id_seq RESTART WITH 1;
ALTER SEQUENCE quiz_questions_id_seq RESTART WITH 1;
ALTER SEQUENCE quiz_attempts_id_seq RESTART WITH 1;
ALTER SEQUENCE quiz_attempt_answers_id_seq RESTART WITH 1;

-- =========================
-- USERS
-- =========================
-- All passwords below are: "password123"
-- Bcrypt hash generated with cost factor 10
-- Valid Hash for "password123": $2a$10$h1etqUgZ1ZJs7/mhkvvd3eTR1DPRhpLUW4DmQxQiYpxVVCDMzL8tW
--
-- NOTE TO TEAM: Use "password123" to log in as any of these users during testing.

INSERT INTO users (name, email, email_verified, password_hash, role, account_status) VALUES
    ('Platform Admin',     'admin@olp.com',          TRUE,  '$2a$10$h1etqUgZ1ZJs7/mhkvvd3eTR1DPRhpLUW4DmQxQiYpxVVCDMzL8tW', 'admin',      'active'),
    ('Dr. Sarah Chen',     'sarah@instructor.com',   TRUE,  '$2a$10$h1etqUgZ1ZJs7/mhkvvd3eTR1DPRhpLUW4DmQxQiYpxVVCDMzL8tW', 'instructor', 'active'),
    ('Prof. James Wilson', 'james@instructor.com',   TRUE,  '$2a$10$h1etqUgZ1ZJs7/mhkvvd3eTR1DPRhpLUW4DmQxQiYpxVVCDMzL8tW', 'instructor', 'active'),
    ('Alice Johnson',      'alice@student.com',      TRUE,  '$2a$10$h1etqUgZ1ZJs7/mhkvvd3eTR1DPRhpLUW4DmQxQiYpxVVCDMzL8tW', 'student',    'active'),
    ('Bob Martinez',       'bob@student.com',        TRUE,  '$2a$10$h1etqUgZ1ZJs7/mhkvvd3eTR1DPRhpLUW4DmQxQiYpxVVCDMzL8tW', 'student',    'active'),
    ('Charlie Park',       'charlie@student.com',    TRUE,  '$2a$10$h1etqUgZ1ZJs7/mhkvvd3eTR1DPRhpLUW4DmQxQiYpxVVCDMzL8tW', 'student',    'active'),
    ('Pending Instructor', 'pending@instructor.com', FALSE, '$2a$10$h1etqUgZ1ZJs7/mhkvvd3eTR1DPRhpLUW4DmQxQiYpxVVCDMzL8tW', 'instructor', 'pending');

-- User IDs after insert:
--   1 = Platform Admin (admin)
--   2 = Dr. Sarah Chen (instructor)
--   3 = Prof. James Wilson (instructor)
--   4 = Alice Johnson (student)
--   5 = Bob Martinez (student)
--   6 = Charlie Park (student)
--   7 = Pending Instructor (instructor, pending)


-- =========================
-- COURSES
-- =========================

INSERT INTO courses (instructor_id, title, description, category, status) VALUES
    (2, 'Web Development Fundamentals',
        'Learn the core building blocks of the web: HTML for structure, CSS for styling, and JavaScript for interactivity. This course takes you from zero to building your first responsive website.',
        'Web Development',
        'published'),

    (2, 'Introduction to Databases',
        'Understand how data is stored, queried, and managed. Covers relational database concepts, SQL syntax, table design, and normalization. Uses PostgreSQL for hands-on exercises.',
        'Databases',
        'published'),

    (3, 'Python for Beginners',
        'A gentle introduction to programming using Python. Covers variables, loops, functions, and basic data structures. No prior coding experience required.',
        'Programming',
        'published'),

    (3, 'Advanced Machine Learning',
        'Deep dive into neural networks, transformers, and reinforcement learning. Prerequisites: Python proficiency and basic statistics.',
        'Data Science',
        'draft'),

    (3, 'Spring Boot 3 Masterclass',
        'Comprehensive guide to building production-ready REST APIs with Spring Boot 3.',
        'Backend Development',
        'pending_review');

-- Link initial course creators as 'owner' in course_instructors (FR-I05, FR-I59)
INSERT INTO course_instructors (course_id, instructor_id, role) VALUES
    (1, 2, 'owner'),
    (1, 3, 'co-instructor'),
    (2, 2, 'owner'),
    (3, 3, 'owner'),
    (4, 3, 'owner'),
    (5, 3, 'owner');

-- Course IDs after insert:
--   1 = Web Development Fundamentals (published, by Sarah #2)
--   2 = Introduction to Databases (published, by Sarah #2)
--   3 = Python for Beginners (published, by James #3)
--   4 = Advanced Machine Learning (draft, by James #3) — should NOT appear in catalog
--   5 = Spring Boot 3 Masterclass (pending_review, by James #3) — awaiting admin approval


-- =========================
-- LECTURES
-- =========================
-- Using real, publicly available YouTube educational videos.

INSERT INTO lectures (course_id, title, youtube_url, video_id, order_index) VALUES
    -- Course 1: Web Development Fundamentals
    (1, 'What is the Web?',
        'https://www.youtube.com/watch?v=hJHvdBlSxug',
        'hJHvdBlSxug', 1),

    (1, 'HTML Crash Course',
        'https://www.youtube.com/watch?v=UB1O30fR-EE',
        'UB1O30fR-EE', 2),

    (1, 'CSS in 100 Seconds',
        'https://www.youtube.com/watch?v=OEV8gMkCHXQ',
        'OEV8gMkCHXQ', 3),

    -- Course 2: Introduction to Databases
    (2, 'What is a Database?',
        'https://www.youtube.com/watch?v=FR4QIeZaPeM',
        'FR4QIeZaPeM', 1),

    (2, 'SQL Tutorial for Beginners',
        'https://www.youtube.com/watch?v=HXV3zeQKqGY',
        'HXV3zeQKqGY', 2),

    -- Course 3: Python for Beginners
    (3, 'Python in 100 Seconds',
        'https://www.youtube.com/watch?v=x7X9w_GIm1s',
        'x7X9w_GIm1s', 1),

    (3, 'Variables and Data Types',
        'https://www.youtube.com/watch?v=kqtD5dpn9C8',
        'kqtD5dpn9C8', 2),

    (3, 'Loops and Conditionals',
        'https://www.youtube.com/watch?v=6iF8Xb7Z3wQ',
        '6iF8Xb7Z3wQ', 3);

-- Lecture IDs after insert:
--   1, 2, 3 = Web Dev lectures
--   4, 5    = Database lectures
--   6, 7, 8 = Python lectures
-- Course 4 (draft) has NO lectures — this is intentional for testing


-- =========================
-- ENROLLMENTS
-- =========================

INSERT INTO enrollments (student_id, course_id) VALUES
    (4, 1),   -- Alice enrolled in Web Development
    (4, 3),   -- Alice enrolled in Python
    (5, 1),   -- Bob enrolled in Web Development
    (6, 2);   -- Charlie enrolled in Databases

-- Enrollment test cases this creates:
--   Alice (4):   enrolled in course 1 and 3, NOT in 2
--   Bob (5):     enrolled in course 1 only, NOT in 2 or 3
--   Charlie (6): enrolled in course 2 only, NOT in 1 or 3
--   Nobody is enrolled in course 4 (which is draft anyway)


-- =========================
-- COURSE STRUCTURE (FR-I06)
-- Modules → Sections → Lessons
-- =========================

INSERT INTO course_modules (course_id, title, description, order_index) VALUES
    (1, 'Module 1: Getting Started with HTML', 'Introduction to web markup and structure', 1),
    (1, 'Module 2: Styling with Modern CSS', 'Cascading Style Sheets, flexbox and grid layouts', 2);

INSERT INTO course_sections (module_id, title, description, order_index) VALUES
    (1, 'Section 1.1: HTML Basics', 'Core elements and page anatomy', 1),
    (1, 'Section 1.2: Semantic HTML', 'Accessible and semantic tag usage', 2),
    (2, 'Section 2.1: CSS Fundamentals', 'Selectors, box model, and cascade', 1);

INSERT INTO lessons (section_id, title, lesson_type, content, content_url, duration_minutes, order_index) VALUES
    (1, 'Introduction to HTML Tags', 'VIDEO', 'Overview of basic HTML syntax and elements', 'https://www.youtube.com/watch?v=UB1O30fR-EE', 15, 1),
    (1, 'HTML Document Skeleton', 'MATERIAL', 'Reference guide and starter template code', NULL, 10, 2),
    (1, 'HTML Quick Check', 'QUIZ', 'Knowledge check on tags and attributes', NULL, 5, 3),
    (2, 'Semantic Markup Best Practices', 'MATERIAL', 'In-depth reading on landmark elements', NULL, 20, 1),
    (2, 'Building an Accessible Blog Page', 'ASSIGNMENT', 'Create a semantic HTML portfolio page', NULL, 45, 2),
    (3, 'Mastering the CSS Box Model', 'VIDEO', 'Detailed visual walkthrough of margin, border, padding', 'https://www.youtube.com/watch?v=rIO5326FgPE', 18, 1);

-- Step 14 / FR-I64: Content Ownership Declarations Seed
INSERT INTO content_declarations (course_id, lesson_id, instructor_id, declaration_text, license_type, source_attribution, takedown_status)
VALUES
    (1, 1, 2, 'I confirm that I own all rights to this video lecture or possess the necessary licenses.', 'ORIGINAL_CREATOR', 'Created by Dr. Sarah Chen for Web Development Fundamentals', 'NONE'),
    (1, 2, 2, 'I confirm that I own all rights to this video lecture or possess the necessary licenses.', 'ORIGINAL_CREATOR', 'Created by Dr. Sarah Chen for Web Development Fundamentals', 'NONE'),
    (2, NULL, 2, 'I confirm that I hold full copyright or appropriate educational licenses for all materials in this course.', 'ORIGINAL_CREATOR', 'Database Systems Curriculum, Dr. Sarah Chen', 'NONE')
ON CONFLICT DO NOTHING;

-- =========================
-- QUIZZES & QUESTIONS (FR-I19, FR-I20)
-- =========================
INSERT INTO quizzes (course_id, module_id, lesson_id, created_by, title, description, instructions, status, total_marks, passing_marks, time_limit_minutes, number_of_questions, max_attempts, available_from, available_until) VALUES
    (1, 1, 3, 2, 'HTML Fundamentals Quick Check', 'Assess understanding of basic HTML tags and document structure', 'Answer all questions within the allotted time.', 'DRAFT', 10.00, 6.00, 15, 2, 2, NULL, NULL);

INSERT INTO questions (course_id, created_by, question_text, question_type, options_json, correct_answer, default_marks, negative_marks, numerical_tolerance, grading_rubric, requires_manual_grading, topic, difficulty, is_bank_question) VALUES
    (1, 2, 'Which HTML element defines the root of an HTML document?', 'MULTIPLE_CHOICE', '["<html>","<head>","<body>","<!DOCTYPE>"]', '<html>', 5.00, 0.00, 0.00, NULL, FALSE, 'HTML Basics', 'EASY', TRUE),
    (1, 2, 'The <head> element contains metadata that is directly rendered in the main browser viewport.', 'TRUE_FALSE', '["TRUE","FALSE"]', 'FALSE', 5.00, 0.00, 0.00, NULL, FALSE, 'HTML Basics', 'EASY', TRUE),
    (1, 2, 'Select all semantic HTML5 landmark tags from the list below.', 'MULTIPLE_SELECT', '["<article>","<section>","<div>","<nav>","<span>"]', '["<article>","<section>","<nav>"]', 4.00, 0.00, 0.00, NULL, FALSE, 'HTML5 Semantics', 'MEDIUM', TRUE),
    (1, 2, 'What is the default port number used by HTTP web traffic?', 'NUMERICAL', NULL, '80', 3.00, 0.00, 0.00, NULL, FALSE, 'Web Networking', 'EASY', TRUE),
    (1, 2, 'Explain the difference between HTML inline and block-level elements with concrete examples.', 'DESCRIPTIVE', NULL, NULL, 10.00, 0.00, 0.00, 'Score 4 marks for defining inline vs block flow, 3 marks for element examples, 3 marks for box-model impact.', TRUE, 'HTML Architecture', 'MEDIUM', TRUE);

INSERT INTO quiz_questions (quiz_id, question_id, order_index, marks, negative_marks, is_required) VALUES
    (1, 1, 1, 5.00, 0.00, TRUE),
    (1, 2, 2, 5.00, 0.00, TRUE);

-- Step 13 / FR-I13: Video Uploads Seed
INSERT INTO video_uploads (id, lesson_id, uploader_id, filename, file_type, total_bytes, received_bytes, chunk_size, total_chunks, status, storage_path, hls_url, dash_url)
VALUES
    ('seed-upload-uuid-001', 1, 2, 'intro_to_web_dev.mp4', 'video/mp4', 52428800, 52428800, 5242880, 10, 'READY', '/uploads/videos/seed-upload-uuid-001.mp4', '/uploads/videos/seed-upload-uuid-001/master.m3u8', '/uploads/videos/seed-upload-uuid-001/manifest.mpd')
ON CONFLICT (id) DO NOTHING;

-- Step 15 / FR-I14: Supplementary Materials Seed
INSERT INTO lecture_materials (id, lesson_id, module_id, uploader_id, title, original_filename, file_url, file_type, mime_type, file_size_bytes, is_downloadable, scan_status)
VALUES
    (1, 1, 1, 2, 'HTML5 Tags Cheat Sheet', 'html5_tags_cheatsheet.pdf', '/uploads/materials/html5_tags_cheatsheet.pdf', 'pdf', 'application/pdf', 1048576, FALSE, 'CLEAN')
ON CONFLICT (id) DO NOTHING;

-- ============================================================
-- STUDENT BACKEND SEED DATA: FR-S68, FR-S70, FR-S62
-- ============================================================

-- FR-S68: Predefined Badges
INSERT INTO badges (id, code, name, description, icon_url, points_required, category) VALUES
    (1, 'FIRST_ENROLLMENT', 'First Step', 'Enrolled in your first course on the platform', '/badges/first_enrollment.svg', 10, 'MILESTONE'),
    (2, 'STREAK_3_DAYS', 'Consistent Learner', 'Maintained an active learning streak for 3 consecutive days', '/badges/streak_3.svg', 30, 'STREAK'),
    (3, 'STREAK_7_DAYS', 'Week Warrior', 'Maintained an active learning streak for 7 consecutive days', '/badges/streak_7.svg', 70, 'STREAK'),
    (4, 'QUIZ_MASTER', 'Quiz Master', 'Scored a passing mark or higher on a course quiz', '/badges/quiz_master.svg', 50, 'ACADEMIC'),
    (5, 'PERFECT_EXAM', 'Exam Ace', 'Achieved high performance on a proctored examination', '/badges/perfect_exam.svg', 100, 'ACADEMIC'),
    (6, 'COURSE_COMPLETED', 'Course Finisher', 'Successfully fulfilled all completion criteria and earned a course certificate', '/badges/course_completed.svg', 150, 'CERTIFICATE'),
    (7, 'ACTIVE_COMMUNICATOR', 'Engaged Student', 'Participated actively in course discussions and community Q&A', '/badges/communicator.svg', 25, 'COMMUNITY')
ON CONFLICT (id) DO NOTHING;

-- FR-S70: Sample Learning Challenge
INSERT INTO learning_challenges (id, course_id, title, description, points_reward, target_type, target_count, start_date, end_date, is_active) VALUES
    (1, 1, 'HTML Mastery Sprint', 'Complete 3 lessons or quizzes in Web Development Fundamentals this week', 50, 'COMPLETE_LESSONS', 3, NOW() - INTERVAL '1 day', NOW() + INTERVAL '14 days', TRUE)
ON CONFLICT (id) DO NOTHING;

-- FR-S62: Sample Course Announcement
INSERT INTO course_announcements (id, course_id, instructor_id, title, content, is_pinned, created_at) VALUES
    (1, 1, 2, 'Welcome to Web Development Fundamentals!', 'Welcome all students to this course! Please make sure to check out Section 1 and post any questions in the discussions tab.', TRUE, NOW())
ON CONFLICT (id) DO NOTHING;

-- V19: Peer leaderboards stay off for child learners (COPPA); per-course toggles cannot override it.
INSERT INTO platform_settings (setting_key, setting_value, category, description)
VALUES ('gamification.leaderboard_enabled', 'false', 'PLATFORM',
        'Peer leaderboards. Off for child learners (COPPA); per-course toggles cannot override it.')
ON CONFLICT (setting_key) DO NOTHING;

-- ============================================================
-- K-3 ARITHMETIC CURRICULUM SEED (Mirrors V23__seed_k3_arithmetic.sql)
-- ============================================================
DO $$
DECLARE
    v_owner_id   INTEGER;
    v_course_id  INTEGER;

    s_count      INTEGER;
    s_compare    INTEGER;
    s_add1       INTEGER;
    s_sub1       INTEGER;
    s_place      INTEGER;
    s_add2       INTEGER;
    s_sub2       INTEGER;
    s_subzero    INTEGER;
    s_mul        INTEGER;
    s_div        INTEGER;
    s_word       INTEGER;

    v_q_id       INTEGER;
    v_item       RECORD;
    v_sub_id     INTEGER;
    v_beta       NUMERIC(6,3);
BEGIN
    SELECT id INTO v_owner_id FROM users WHERE email = 'sarah@instructor.com' LIMIT 1;
    IF v_owner_id IS NULL THEN
        SELECT id INTO v_owner_id FROM users WHERE email = 'admin@olp.com' LIMIT 1;
    END IF;
    IF v_owner_id IS NULL THEN
        INSERT INTO users (name, email, email_verified, password_hash, role, account_status)
        VALUES ('MySlate Curriculum', 'curriculum@myslate.internal', FALSE, '!seed-curriculum-owner-no-login', 'instructor', 'active')
        ON CONFLICT (email) DO NOTHING;
        SELECT id INTO v_owner_id FROM users WHERE email = 'curriculum@myslate.internal' LIMIT 1;
    END IF;

    SELECT id INTO v_course_id FROM courses WHERE title = 'K-3 Arithmetic Foundations' AND is_deleted = FALSE LIMIT 1;
    IF v_course_id IS NULL THEN
        INSERT INTO courses (instructor_id, title, description, category, status, price)
        VALUES (
            v_owner_id,
            'K-3 Arithmetic Foundations',
            'Hands-on early arithmetic from counting and comparing (ages 4-5) through regrouping, place value (ages 6-7), subtraction across zero, equal groups, and word problems (ages 8-9).',
            'K-3 Arithmetic',
            'published',
            0.00
        )
        RETURNING id INTO v_course_id;
    END IF;

    INSERT INTO course_instructors (course_id, instructor_id, role)
    VALUES (v_course_id, v_owner_id, 'owner')
    ON CONFLICT (course_id, instructor_id) DO NOTHING;

    INSERT INTO subtopics (course_id, parent_id, name, slug, band)
    VALUES (v_course_id, NULL, 'Counting to 10', 'counting-to-10', '4-5')
    ON CONFLICT (course_id, slug) DO UPDATE
        SET band = COALESCE(subtopics.band, EXCLUDED.band);
    SELECT id INTO s_count FROM subtopics WHERE course_id = v_course_id AND slug = 'counting-to-10';

    INSERT INTO subtopics (course_id, parent_id, name, slug, band)
    VALUES (v_course_id, s_count, 'Comparing Numbers', 'number-comparison', '4-5')
    ON CONFLICT (course_id, slug) DO UPDATE
        SET band = COALESCE(subtopics.band, EXCLUDED.band),
            parent_id = COALESCE(subtopics.parent_id, EXCLUDED.parent_id);
    SELECT id INTO s_compare FROM subtopics WHERE course_id = v_course_id AND slug = 'number-comparison';

    INSERT INTO subtopics (course_id, parent_id, name, slug, band)
    VALUES (v_course_id, s_count, 'Single-Digit Addition', 'single-digit-addition', '4-5')
    ON CONFLICT (course_id, slug) DO UPDATE
        SET band = COALESCE(subtopics.band, EXCLUDED.band),
            parent_id = COALESCE(subtopics.parent_id, EXCLUDED.parent_id);
    SELECT id INTO s_add1 FROM subtopics WHERE course_id = v_course_id AND slug = 'single-digit-addition';

    INSERT INTO subtopics (course_id, parent_id, name, slug, band)
    VALUES (v_course_id, s_add1, 'Single-Digit Subtraction', 'single-digit-subtraction', '6-7')
    ON CONFLICT (course_id, slug) DO UPDATE
        SET band = COALESCE(subtopics.band, EXCLUDED.band),
            parent_id = COALESCE(subtopics.parent_id, EXCLUDED.parent_id);
    SELECT id INTO s_sub1 FROM subtopics WHERE course_id = v_course_id AND slug = 'single-digit-subtraction';

    INSERT INTO subtopics (course_id, parent_id, name, slug, band)
    VALUES (v_course_id, s_compare, 'Place Value: Tens & Ones', 'place-value-tens-ones', '6-7')
    ON CONFLICT (course_id, slug) DO UPDATE
        SET band = COALESCE(subtopics.band, EXCLUDED.band),
            parent_id = COALESCE(subtopics.parent_id, EXCLUDED.parent_id);
    SELECT id INTO s_place FROM subtopics WHERE course_id = v_course_id AND slug = 'place-value-tens-ones';

    INSERT INTO subtopics (course_id, parent_id, name, slug, band)
    VALUES (v_course_id, s_place, '2-Digit Addition with Regrouping', 'two-digit-addition-regrouping', '6-7')
    ON CONFLICT (course_id, slug) DO UPDATE
        SET band = COALESCE(subtopics.band, EXCLUDED.band),
            parent_id = COALESCE(subtopics.parent_id, EXCLUDED.parent_id);
    SELECT id INTO s_add2 FROM subtopics WHERE course_id = v_course_id AND slug = 'two-digit-addition-regrouping';

    INSERT INTO subtopics (course_id, parent_id, name, slug, band)
    VALUES (v_course_id, s_sub1, '2-Digit Subtraction with Regrouping', 'two-digit-subtraction-regrouping', '6-7')
    ON CONFLICT (course_id, slug) DO UPDATE
        SET band = COALESCE(subtopics.band, EXCLUDED.band),
            parent_id = COALESCE(subtopics.parent_id, EXCLUDED.parent_id);
    SELECT id INTO s_sub2 FROM subtopics WHERE course_id = v_course_id AND slug = 'two-digit-subtraction-regrouping';

    INSERT INTO subtopics (course_id, parent_id, name, slug, band)
    VALUES (v_course_id, s_sub2, 'Subtraction Across Zero', 'subtraction-across-zero', '8-9')
    ON CONFLICT (course_id, slug) DO UPDATE
        SET band = COALESCE(subtopics.band, EXCLUDED.band),
            parent_id = COALESCE(subtopics.parent_id, EXCLUDED.parent_id);
    SELECT id INTO s_subzero FROM subtopics WHERE course_id = v_course_id AND slug = 'subtraction-across-zero';

    INSERT INTO subtopics (course_id, parent_id, name, slug, band)
    VALUES (v_course_id, s_add2, 'Multiplication as Equal Groups', 'multiplication-equal-groups', '8-9')
    ON CONFLICT (course_id, slug) DO UPDATE
        SET band = COALESCE(subtopics.band, EXCLUDED.band),
            parent_id = COALESCE(subtopics.parent_id, EXCLUDED.parent_id);
    SELECT id INTO s_mul FROM subtopics WHERE course_id = v_course_id AND slug = 'multiplication-equal-groups';

    INSERT INTO subtopics (course_id, parent_id, name, slug, band)
    VALUES (v_course_id, s_mul, 'Division as Equal Sharing', 'division-equal-sharing', '8-9')
    ON CONFLICT (course_id, slug) DO UPDATE
        SET band = COALESCE(subtopics.band, EXCLUDED.band),
            parent_id = COALESCE(subtopics.parent_id, EXCLUDED.parent_id);
    SELECT id INTO s_div FROM subtopics WHERE course_id = v_course_id AND slug = 'division-equal-sharing';

    INSERT INTO subtopics (course_id, parent_id, name, slug, band)
    VALUES (v_course_id, s_sub2, 'Arithmetic Word Problems', 'arithmetic-word-problems', '8-9')
    ON CONFLICT (course_id, slug) DO UPDATE
        SET band = COALESCE(subtopics.band, EXCLUDED.band),
            parent_id = COALESCE(subtopics.parent_id, EXCLUDED.parent_id);
    SELECT id INTO s_word FROM subtopics WHERE course_id = v_course_id AND slug = 'arithmetic-word-problems';

    INSERT INTO subtopic_cooccurrence (subtopic_a_id, subtopic_b_id, score)
    VALUES
        (LEAST(s_place, s_sub2), GREATEST(s_place, s_sub2), 0.8500),
        (LEAST(s_place, s_add2), GREATEST(s_place, s_add2), 0.8500),
        (LEAST(s_add2,  s_sub2), GREATEST(s_add2,  s_sub2), 0.7000),
        (LEAST(s_add2,  s_word), GREATEST(s_add2,  s_word), 0.6500),
        (LEAST(s_mul,   s_div),  GREATEST(s_mul,   s_div),  0.8000)
    ON CONFLICT (subtopic_a_id, subtopic_b_id) DO NOTHING;

    FOR v_item IN
        SELECT * FROM (VALUES
            ('counting-to-10', 'Counting to 10', 'EASY', 'MULTIPLE_CHOICE',
             'Count the stars: * * * * *. How many stars?', '["3","4","5","6"]', '5',
             'Point to each star once and count from 1 to 5.'),
            ('counting-to-10', 'Counting to 10', 'EASY', 'MULTIPLE_CHOICE',
             'Which number comes right after 6?', '["5","6","7","8"]', '7',
             'Count up one hop from 6 to get 7.'),
            ('counting-to-10', 'Counting to 10', 'EASY', 'MULTIPLE_CHOICE',
             'Count the dots: o o o. How many dots?', '["2","3","4","5"]', '3',
             'Touch each dot and count: 1, 2, 3.'),
            ('counting-to-10', 'Counting to 10', 'MEDIUM', 'MULTIPLE_CHOICE',
             'Which number comes right before 5?', '["2","3","4","6"]', '4',
             'Step back one number from 5 to reach 4.'),

            ('number-comparison', 'Comparing Numbers', 'EASY', 'MULTIPLE_CHOICE',
             'Which number is bigger: 4 or 7?', '["4","7"]', '7',
             '7 is further right on the number line than 4.'),
            ('number-comparison', 'Comparing Numbers', 'EASY', 'MULTIPLE_CHOICE',
             'Which number is smaller: 9 or 3?', '["3","9"]', '3',
             '3 has fewer counters than 9.'),
            ('number-comparison', 'Comparing Numbers', 'EASY', 'MULTIPLE_CHOICE',
             'Which number is bigger: 8 or 5?', '["5","8"]', '8',
             'Count up from 5 to reach 8, so 8 is bigger.'),
            ('number-comparison', 'Comparing Numbers', 'MEDIUM', 'MULTIPLE_CHOICE',
             'Which number is smaller: 2 or 6?', '["2","6"]', '2',
             '2 comes before 6 when counting up.'),

            ('single-digit-addition', 'Single-Digit Addition', 'EASY', 'NUMERICAL',
             'What is 3 + 4?', NULL, '7',
             'Start at 3 and count forward 4 hops: 4, 5, 6, 7.'),
            ('single-digit-addition', 'Single-Digit Addition', 'EASY', 'NUMERICAL',
             'What is 5 + 2?', NULL, '7',
             'Start at 5 and hop forward 2: 6, 7.'),
            ('single-digit-addition', 'Single-Digit Addition', 'MEDIUM', 'NUMERICAL',
             'What is 4 + 5?', NULL, '9',
             'Put 4 blocks and 5 blocks together to make 9.'),
            ('single-digit-addition', 'Single-Digit Addition', 'MEDIUM', 'NUMERICAL',
             'What is 6 + 3?', NULL, '9',
             'Start at 6 and count up 3 hops to 9.'),

            ('single-digit-subtraction', 'Single-Digit Subtraction', 'EASY', 'NUMERICAL',
             'What is 9 - 4?', NULL, '5',
             'Start at 9 and count back 4 hops to 5.'),
            ('single-digit-subtraction', 'Single-Digit Subtraction', 'EASY', 'NUMERICAL',
             'What is 8 - 3?', NULL, '5',
             'Take away 3 from 8 to leave 5.'),
            ('single-digit-subtraction', 'Single-Digit Subtraction', 'MEDIUM', 'NUMERICAL',
             'What is 7 - 2?', NULL, '5',
             'Start at 7 and hop back 2 to 5.'),
            ('single-digit-subtraction', 'Single-Digit Subtraction', 'MEDIUM', 'NUMERICAL',
             'What is 10 - 6?', NULL, '4',
             'Take away 6 from a ten-frame to leave 4.'),

            ('place-value-tens-ones', 'Place Value: Tens & Ones', 'EASY', 'NUMERICAL',
             'How many tens are in 42?', NULL, '4',
             '42 is made of 4 ten-rods and 2 one-cubes.'),
            ('place-value-tens-ones', 'Place Value: Tens & Ones', 'EASY', 'NUMERICAL',
             'How many ones are in 37?', NULL, '7',
             'The rightmost digit in 37 is 7 ones.'),
            ('place-value-tens-ones', 'Place Value: Tens & Ones', 'MEDIUM', 'NUMERICAL',
             'What number has 5 tens and 2 ones?', NULL, '52',
             '5 tens is 50, plus 2 ones makes 52.'),
            ('place-value-tens-ones', 'Place Value: Tens & Ones', 'MEDIUM', 'NUMERICAL',
             'What number has 3 tens and 8 ones?', NULL, '38',
             '3 tens is 30, plus 8 ones makes 38.'),

            ('two-digit-addition-regrouping', '2-Digit Addition with Regrouping', 'EASY', 'NUMERICAL',
             'What is 28 + 15?', NULL, '43',
             '8 + 5 = 13 (1 ten and 3 ones). Add the carried ten: 2 + 1 + 1 = 4 tens -> 43.'),
            ('two-digit-addition-regrouping', '2-Digit Addition with Regrouping', 'MEDIUM', 'NUMERICAL',
             'What is 37 + 26?', NULL, '63',
             '7 + 6 = 13. Carry 1 ten: 3 + 2 + 1 = 6 tens -> 63.'),
            ('two-digit-addition-regrouping', '2-Digit Addition with Regrouping', 'MEDIUM', 'NUMERICAL',
             'What is 49 + 18?', NULL, '67',
             '9 + 8 = 17. Carry 1 ten: 4 + 1 + 1 = 6 tens -> 67.'),
            ('two-digit-addition-regrouping', '2-Digit Addition with Regrouping', 'HARD', 'NUMERICAL',
             'What is 56 + 27?', NULL, '83',
             '6 + 7 = 13. Carry 1 ten: 5 + 2 + 1 = 8 tens -> 83.'),

            ('two-digit-subtraction-regrouping', '2-Digit Subtraction with Regrouping', 'EASY', 'NUMERICAL',
             'What is 42 - 17?', NULL, '25',
             'Trade 1 ten from 42 so you have 3 tens and 12 ones: 12 - 7 = 5, 3 - 1 = 2 -> 25.'),
            ('two-digit-subtraction-regrouping', '2-Digit Subtraction with Regrouping', 'MEDIUM', 'NUMERICAL',
             'What is 53 - 28?', NULL, '25',
             'Trade 1 ten so 53 becomes 4 tens and 13 ones: 13 - 8 = 5, 4 - 2 = 2 -> 25.'),
            ('two-digit-subtraction-regrouping', '2-Digit Subtraction with Regrouping', 'MEDIUM', 'NUMERICAL',
             'What is 61 - 24?', NULL, '37',
             'Trade 1 ten: 11 - 4 = 7 ones, 5 - 2 = 3 tens -> 37.'),
            ('two-digit-subtraction-regrouping', '2-Digit Subtraction with Regrouping', 'HARD', 'NUMERICAL',
             'What is 74 - 39?', NULL, '35',
             'Trade 1 ten: 14 - 9 = 5 ones, 6 - 3 = 3 tens -> 35.'),

            ('subtraction-across-zero', 'Subtraction Across Zero', 'EASY', 'NUMERICAL',
             'What is 102 - 17?', NULL, '85',
             'Borrow 1 hundred into 10 tens, then lend 1 ten to the ones: 9 tens and 12 ones minus 17 = 85.'),
            ('subtraction-across-zero', 'Subtraction Across Zero', 'MEDIUM', 'NUMERICAL',
             'What is 100 - 36?', NULL, '64',
             'Regroup 100 into 9 tens and 10 ones: 10 - 6 = 4, 9 - 3 = 6 -> 64.'),
            ('subtraction-across-zero', 'Subtraction Across Zero', 'MEDIUM', 'NUMERICAL',
             'What is 204 - 58?', NULL, '146',
             'Regroup across zero to 1 hundred, 9 tens, 14 ones: 14 - 8 = 6, 9 - 5 = 4, 1 - 0 = 1 -> 146.'),
            ('subtraction-across-zero', 'Subtraction Across Zero', 'HARD', 'NUMERICAL',
             'What is 301 - 145?', NULL, '156',
             'Regroup across zero to 2 hundreds, 9 tens, 11 ones: 11 - 5 = 6, 9 - 4 = 5, 2 - 1 = 1 -> 156.'),

            ('multiplication-equal-groups', 'Multiplication as Equal Groups', 'EASY', 'NUMERICAL',
             'What is 3 x 4?', NULL, '12',
             '3 equal groups of 4: 4 + 4 + 4 = 12.'),
            ('multiplication-equal-groups', 'Multiplication as Equal Groups', 'EASY', 'NUMERICAL',
             'What is 4 x 5?', NULL, '20',
             'Skip-count by 5 four times: 5, 10, 15, 20.'),
            ('multiplication-equal-groups', 'Multiplication as Equal Groups', 'MEDIUM', 'NUMERICAL',
             'What is 6 x 3?', NULL, '18',
             '6 equal groups of 3 equals 18.'),
            ('multiplication-equal-groups', 'Multiplication as Equal Groups', 'HARD', 'NUMERICAL',
             'What is 5 x 5?', NULL, '25',
             '5 equal groups of 5: 5, 10, 15, 20, 25.'),

            ('division-equal-sharing', 'Division as Equal Sharing', 'EASY', 'NUMERICAL',
             'What is 12 / 3?', NULL, '4',
             'Share 12 items equally into 3 groups: 4 in each group.'),
            ('division-equal-sharing', 'Division as Equal Sharing', 'EASY', 'NUMERICAL',
             'What is 15 / 5?', NULL, '3',
             'Share 15 items equally into 5 groups: 3 in each group.'),
            ('division-equal-sharing', 'Division as Equal Sharing', 'MEDIUM', 'NUMERICAL',
             'What is 18 / 3?', NULL, '6',
             '3 groups of 6 make 18, so 18 / 3 = 6.'),
            ('division-equal-sharing', 'Division as Equal Sharing', 'HARD', 'NUMERICAL',
             'What is 20 / 4?', NULL, '5',
             'Share 20 equally into 4 groups: 5 in each group.'),

            ('arithmetic-word-problems', 'Arithmetic Word Problems', 'EASY', 'NUMERICAL',
             'Maya had 8 apples and got 5 more. How many apples does she have altogether?', NULL, '13',
             'Getting more means add: 8 + 5 = 13.'),
            ('arithmetic-word-problems', 'Arithmetic Word Problems', 'EASY', 'NUMERICAL',
             'Sam had 14 stickers and gave away 6. How many stickers are left?', NULL, '8',
             'Giving away means subtract: 14 - 6 = 8.'),
            ('arithmetic-word-problems', 'Arithmetic Word Problems', 'MEDIUM', 'NUMERICAL',
             'There are 4 bags with 3 marbles in each bag. How many marbles in total?', NULL, '12',
             'Equal bags mean multiply: 4 x 3 = 12.'),
            ('arithmetic-word-problems', 'Arithmetic Word Problems', 'MEDIUM', 'NUMERICAL',
             'There are 15 cookies shared equally among 3 friends. How many cookies does each friend get?', NULL, '5',
             'Sharing equally means divide: 15 / 3 = 5.')
        ) AS t(slug, topic, difficulty, qtype, qtext, options_json, correct_answer, explanation)
    LOOP
        SELECT id INTO v_sub_id FROM subtopics WHERE course_id = v_course_id AND slug = v_item.slug;

        SELECT id INTO v_q_id
        FROM questions
        WHERE course_id = v_course_id AND question_text = v_item.qtext
        LIMIT 1;

        IF v_q_id IS NULL THEN
            INSERT INTO questions (
                course_id, created_by, question_text, question_type, options_json,
                correct_answer, default_marks, negative_marks, numerical_tolerance,
                requires_manual_grading, topic, difficulty, explanation,
                is_bank_question, origin, is_latest
            ) VALUES (
                v_course_id, v_owner_id, v_item.qtext, v_item.qtype, v_item.options_json,
                v_item.correct_answer, 1.00, 0.00, 0.00,
                FALSE, v_item.topic, v_item.difficulty, v_item.explanation,
                TRUE, 'MANUAL', TRUE
            )
            RETURNING id INTO v_q_id;
        END IF;

        INSERT INTO question_subtopics (question_id, subtopic_id, weight, source)
        VALUES (v_q_id, v_sub_id, 1.000, 'MANUAL')
        ON CONFLICT (question_id, subtopic_id) DO NOTHING;

        v_beta := CASE v_item.difficulty
            WHEN 'EASY' THEN -0.500
            WHEN 'HARD' THEN 0.500
            ELSE 0.000
        END;

        INSERT INTO question_stats (question_id, elo_difficulty, times_served, times_correct, response_samples)
        VALUES (v_q_id, v_beta, 0, 0, 0)
        ON CONFLICT (question_id) DO NOTHING;
    END LOOP;
END $$;

-- Option B (#39): Seed K-3 Reading Foundations and K-3 Writing Foundations courses
-- with developmental bands (4-5 / 6-7 / 8-9), parent_id prerequisite links, and
-- tagged SHORT_ANSWER practice questions so Reading Coach and Writing Studio feed
-- the real MasteryService + parent mastery dashboard.
--
-- Idempotent and safe on both empty Flyway-only databases and already-seeded DBs.
-- Mirrored into db/03-seed.sql.

DO $$
DECLARE
    v_owner_id    INTEGER;
    v_read_id     INTEGER;
    v_write_id    INTEGER;

    s_sounds      INTEGER;
    s_cvc         INTEGER;
    s_silente     INTEGER;
    s_digraph     INTEGER;
    s_vteam       INTEGER;
    s_fluency     INTEGER;

    s_trace_bd    INTEGER;
    s_trace_pq    INTEGER;
    s_cvc_sp      INTEGER;
    s_phon_sp     INTEGER;
    s_silente_sp  INTEGER;

    v_q_id        INTEGER;
    v_sub_id      INTEGER;
    v_item        RECORD;
    v_beta        NUMERIC(6,3);
BEGIN
    SELECT id INTO v_owner_id FROM users WHERE email = 'sarah@instructor.com' LIMIT 1;
    IF v_owner_id IS NULL THEN
        SELECT id INTO v_owner_id FROM users WHERE email = 'admin@olp.com' LIMIT 1;
    END IF;
    IF v_owner_id IS NULL THEN
        INSERT INTO users (name, email, email_verified, password_hash, role, account_status)
        VALUES ('MySlate Curriculum', 'curriculum@myslate.internal', FALSE, '!seed-curriculum-owner-no-login', 'instructor', 'active')
        ON CONFLICT (email) DO NOTHING;
        SELECT id INTO v_owner_id FROM users WHERE email = 'curriculum@myslate.internal' LIMIT 1;
    END IF;

    -- Reading course
    SELECT id INTO v_read_id FROM courses WHERE title = 'K-3 Reading Foundations' AND is_deleted = FALSE LIMIT 1;
    IF v_read_id IS NULL THEN
        INSERT INTO courses (instructor_id, title, description, category, status, price)
        VALUES (
            v_owner_id,
            'K-3 Reading Foundations',
            'Voice-first early reading from letter sounds and CVC words (4-5) through silent-e, digraphs (6-7), vowel teams, and short-story fluency (8-9).',
            'K-3 Reading',
            'published',
            0.00
        )
        RETURNING id INTO v_read_id;
    END IF;

    INSERT INTO course_instructors (course_id, instructor_id, role)
    VALUES (v_read_id, v_owner_id, 'owner')
    ON CONFLICT (course_id, instructor_id) DO NOTHING;

    INSERT INTO subtopics (course_id, parent_id, name, slug, band)
    VALUES (v_read_id, NULL, 'Letter Sounds', 'letter-sounds', '4-5')
    ON CONFLICT (course_id, slug) DO UPDATE SET band = COALESCE(subtopics.band, EXCLUDED.band);
    SELECT id INTO s_sounds FROM subtopics WHERE course_id = v_read_id AND slug = 'letter-sounds';

    INSERT INTO subtopics (course_id, parent_id, name, slug, band)
    VALUES (v_read_id, s_sounds, 'CVC Short Vowels', 'cvc-short-vowels', '4-5')
    ON CONFLICT (course_id, slug) DO UPDATE SET band = COALESCE(subtopics.band, EXCLUDED.band), parent_id = COALESCE(subtopics.parent_id, EXCLUDED.parent_id);
    SELECT id INTO s_cvc FROM subtopics WHERE course_id = v_read_id AND slug = 'cvc-short-vowels';

    INSERT INTO subtopics (course_id, parent_id, name, slug, band)
    VALUES (v_read_id, s_cvc, 'Silent-E Words', 'silent-e-words', '6-7')
    ON CONFLICT (course_id, slug) DO UPDATE SET band = COALESCE(subtopics.band, EXCLUDED.band), parent_id = COALESCE(subtopics.parent_id, EXCLUDED.parent_id);
    SELECT id INTO s_silente FROM subtopics WHERE course_id = v_read_id AND slug = 'silent-e-words';

    INSERT INTO subtopics (course_id, parent_id, name, slug, band)
    VALUES (v_read_id, s_cvc, 'Digraphs (sh, th, ch)', 'digraphs-sh-th-ch', '6-7')
    ON CONFLICT (course_id, slug) DO UPDATE SET band = COALESCE(subtopics.band, EXCLUDED.band), parent_id = COALESCE(subtopics.parent_id, EXCLUDED.parent_id);
    SELECT id INTO s_digraph FROM subtopics WHERE course_id = v_read_id AND slug = 'digraphs-sh-th-ch';

    INSERT INTO subtopics (course_id, parent_id, name, slug, band)
    VALUES (v_read_id, s_silente, 'Vowel Teams (oa, ee, ea)', 'vowel-teams', '8-9')
    ON CONFLICT (course_id, slug) DO UPDATE SET band = COALESCE(subtopics.band, EXCLUDED.band), parent_id = COALESCE(subtopics.parent_id, EXCLUDED.parent_id);
    SELECT id INTO s_vteam FROM subtopics WHERE course_id = v_read_id AND slug = 'vowel-teams';

    INSERT INTO subtopics (course_id, parent_id, name, slug, band)
    VALUES (v_read_id, s_vteam, 'Reading Fluency', 'reading-fluency', '8-9')
    ON CONFLICT (course_id, slug) DO UPDATE SET band = COALESCE(subtopics.band, EXCLUDED.band), parent_id = COALESCE(subtopics.parent_id, EXCLUDED.parent_id);
    SELECT id INTO s_fluency FROM subtopics WHERE course_id = v_read_id AND slug = 'reading-fluency';

    FOR v_item IN
        SELECT * FROM (VALUES
            ('letter-sounds', 'Letter Sounds', 'EASY', 'Read aloud: "red"', 'red', 'Blend r-e-d smoothly.'),
            ('letter-sounds', 'Letter Sounds', 'EASY', 'Read aloud: "sun"', 'sun', 'Blend s-u-n smoothly.'),
            ('cvc-short-vowels', 'CVC Short Vowels', 'EASY', 'Read aloud: "cat"', 'cat', 'Short a sound in the middle: c-a-t.'),
            ('cvc-short-vowels', 'CVC Short Vowels', 'EASY', 'Read aloud: "hop"', 'hop', 'Short o sound in the middle: h-o-p.'),
            ('silent-e-words', 'Silent-E Words', 'MEDIUM', 'Read aloud: "cake"', 'cake', 'Silent e helps a say its name.'),
            ('silent-e-words', 'Silent-E Words', 'MEDIUM', 'Read aloud: "cape"', 'cape', 'Silent e makes a long: cape.'),
            ('digraphs-sh-th-ch', 'Digraphs (sh, th, ch)', 'MEDIUM', 'Read aloud: "ship"', 'ship', 's and h team up to say /sh/.'),
            ('digraphs-sh-th-ch', 'Digraphs (sh, th, ch)', 'MEDIUM', 'Read aloud: "thin"', 'thin', 't and h team up to say /th/.'),
            ('vowel-teams', 'Vowel Teams (oa, ee, ea)', 'MEDIUM', 'Read aloud: "boat"', 'boat', 'oa says the long o sound.'),
            ('vowel-teams', 'Vowel Teams (oa, ee, ea)', 'HARD', 'Read aloud: "seed"', 'seed', 'ee says the long e sound.'),
            ('reading-fluency', 'Reading Fluency', 'HARD', 'Read aloud: "bright"', 'bright', 'igh says the long i sound.'),
            ('reading-fluency', 'Reading Fluency', 'HARD', 'Read aloud: "beach"', 'beach', 'ea says long e and ch ends the word.')
        ) AS t(slug, topic, difficulty, qtext, correct_answer, explanation)
    LOOP
        SELECT id INTO v_sub_id FROM subtopics WHERE course_id = v_read_id AND slug = v_item.slug;
        SELECT id INTO v_q_id FROM questions WHERE course_id = v_read_id AND question_text = v_item.qtext LIMIT 1;
        IF v_q_id IS NULL THEN
            INSERT INTO questions (
                course_id, created_by, question_text, question_type, correct_answer,
                default_marks, negative_marks, numerical_tolerance, requires_manual_grading,
                topic, difficulty, explanation, is_bank_question, origin, is_latest
            ) VALUES (
                v_read_id, v_owner_id, v_item.qtext, 'SHORT_ANSWER', v_item.correct_answer,
                1.00, 0.00, 0.00, FALSE,
                v_item.topic, v_item.difficulty, v_item.explanation, TRUE, 'MANUAL', TRUE
            ) RETURNING id INTO v_q_id;
        END IF;
        INSERT INTO question_subtopics (question_id, subtopic_id, weight, source)
        VALUES (v_q_id, v_sub_id, 1.000, 'MANUAL')
        ON CONFLICT (question_id, subtopic_id) DO NOTHING;
        v_beta := CASE v_item.difficulty WHEN 'EASY' THEN -0.500 WHEN 'HARD' THEN 0.500 ELSE 0.000 END;
        INSERT INTO question_stats (question_id, elo_difficulty, times_served, times_correct, response_samples)
        VALUES (v_q_id, v_beta, 0, 0, 0)
        ON CONFLICT (question_id) DO NOTHING;
    END LOOP;

    -- Writing course
    SELECT id INTO v_write_id FROM courses WHERE title = 'K-3 Writing Foundations' AND is_deleted = FALSE LIMIT 1;
    IF v_write_id IS NULL THEN
        INSERT INTO courses (instructor_id, title, description, category, status, price)
        VALUES (
            v_owner_id,
            'K-3 Writing Foundations',
            'Hands-on letter tracing (b/d, p/q), CVC spelling, phonetic spelling, and silent-e writing for ages 4-9.',
            'K-3 Writing',
            'published',
            0.00
        )
        RETURNING id INTO v_write_id;
    END IF;

    INSERT INTO course_instructors (course_id, instructor_id, role)
    VALUES (v_write_id, v_owner_id, 'owner')
    ON CONFLICT (course_id, instructor_id) DO NOTHING;

    INSERT INTO subtopics (course_id, parent_id, name, slug, band)
    VALUES (v_write_id, NULL, 'Letter Tracing b/d', 'letter-tracing-bd', '4-5')
    ON CONFLICT (course_id, slug) DO UPDATE SET band = COALESCE(subtopics.band, EXCLUDED.band);
    SELECT id INTO s_trace_bd FROM subtopics WHERE course_id = v_write_id AND slug = 'letter-tracing-bd';

    INSERT INTO subtopics (course_id, parent_id, name, slug, band)
    VALUES (v_write_id, s_trace_bd, 'Letter Tracing p/q', 'letter-tracing-pq', '4-5')
    ON CONFLICT (course_id, slug) DO UPDATE SET band = COALESCE(subtopics.band, EXCLUDED.band), parent_id = COALESCE(subtopics.parent_id, EXCLUDED.parent_id);
    SELECT id INTO s_trace_pq FROM subtopics WHERE course_id = v_write_id AND slug = 'letter-tracing-pq';

    INSERT INTO subtopics (course_id, parent_id, name, slug, band)
    VALUES (v_write_id, s_trace_bd, 'CVC Spelling', 'cvc-spelling', '6-7')
    ON CONFLICT (course_id, slug) DO UPDATE SET band = COALESCE(subtopics.band, EXCLUDED.band), parent_id = COALESCE(subtopics.parent_id, EXCLUDED.parent_id);
    SELECT id INTO s_cvc_sp FROM subtopics WHERE course_id = v_write_id AND slug = 'cvc-spelling';

    INSERT INTO subtopics (course_id, parent_id, name, slug, band)
    VALUES (v_write_id, s_cvc_sp, 'Phonetic Spelling', 'phonetic-spelling', '6-7')
    ON CONFLICT (course_id, slug) DO UPDATE SET band = COALESCE(subtopics.band, EXCLUDED.band), parent_id = COALESCE(subtopics.parent_id, EXCLUDED.parent_id);
    SELECT id INTO s_phon_sp FROM subtopics WHERE course_id = v_write_id AND slug = 'phonetic-spelling';

    INSERT INTO subtopics (course_id, parent_id, name, slug, band)
    VALUES (v_write_id, s_phon_sp, 'Silent-E Spelling', 'silent-e-spelling', '8-9')
    ON CONFLICT (course_id, slug) DO UPDATE SET band = COALESCE(subtopics.band, EXCLUDED.band), parent_id = COALESCE(subtopics.parent_id, EXCLUDED.parent_id);
    SELECT id INTO s_silente_sp FROM subtopics WHERE course_id = v_write_id AND slug = 'silent-e-spelling';

    FOR v_item IN
        SELECT * FROM (VALUES
            ('letter-tracing-bd', 'Letter Tracing b/d', 'EASY', 'Trace b and spell: boy', 'boy', 'b has a tall bat first, then the round ball to the right.'),
            ('letter-tracing-bd', 'Letter Tracing b/d', 'EASY', 'Trace d and spell: dog', 'dog', 'd starts with the round curve on the left, then the tall stick.'),
            ('letter-tracing-pq', 'Letter Tracing p/q', 'EASY', 'Trace p and spell: pen', 'pen', 'p goes down first, then hops around to the right.'),
            ('letter-tracing-pq', 'Letter Tracing p/q', 'EASY', 'Trace q and spell: quit', 'quit', 'q curves left first, then drops straight down.'),
            ('cvc-spelling', 'CVC Spelling', 'MEDIUM', 'Spell: cat', 'cat', 'Listen to all three sounds: c-a-t.'),
            ('cvc-spelling', 'CVC Spelling', 'MEDIUM', 'Spell: pin', 'pin', 'Short i sits between p and n.'),
            ('phonetic-spelling', 'Phonetic Spelling', 'MEDIUM', 'Spell: phone', 'phone', 'ph makes the /f/ sound at the start.'),
            ('phonetic-spelling', 'Phonetic Spelling', 'HARD', 'Spell: school', 'school', 'sch makes the /sk/ sound here.'),
            ('silent-e-spelling', 'Silent-E Spelling', 'HARD', 'Spell: hope', 'hope', 'Add silent e so o says its name.'),
            ('silent-e-spelling', 'Silent-E Spelling', 'HARD', 'Spell: cake', 'cake', 'Add silent e at the end for long a.')
        ) AS t(slug, topic, difficulty, qtext, correct_answer, explanation)
    LOOP
        SELECT id INTO v_sub_id FROM subtopics WHERE course_id = v_write_id AND slug = v_item.slug;
        SELECT id INTO v_q_id FROM questions WHERE course_id = v_write_id AND question_text = v_item.qtext LIMIT 1;
        IF v_q_id IS NULL THEN
            INSERT INTO questions (
                course_id, created_by, question_text, question_type, correct_answer,
                default_marks, negative_marks, numerical_tolerance, requires_manual_grading,
                topic, difficulty, explanation, is_bank_question, origin, is_latest
            ) VALUES (
                v_write_id, v_owner_id, v_item.qtext, 'SHORT_ANSWER', v_item.correct_answer,
                1.00, 0.00, 0.00, FALSE,
                v_item.topic, v_item.difficulty, v_item.explanation, TRUE, 'MANUAL', TRUE
            ) RETURNING id INTO v_q_id;
        END IF;
        INSERT INTO question_subtopics (question_id, subtopic_id, weight, source)
        VALUES (v_q_id, v_sub_id, 1.000, 'MANUAL')
        ON CONFLICT (question_id, subtopic_id) DO NOTHING;
        v_beta := CASE v_item.difficulty WHEN 'EASY' THEN -0.500 WHEN 'HARD' THEN 0.500 ELSE 0.000 END;
        INSERT INTO question_stats (question_id, elo_difficulty, times_served, times_correct, response_samples)
        VALUES (v_q_id, v_beta, 0, 0, 0)
        ON CONFLICT (question_id) DO NOTHING;
    END LOOP;
END $$;
