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

-- Expand K-3 seeded curriculum across all 22 existing banded subtopics (V23 + V24):
--   +60 K-3 Arithmetic Foundations items (44 -> 104)
--   +50 K-3 Reading Foundations items    (12 -> 62)
--   +40 K-3 Writing Foundations items    (10 -> 50)
--   Total: +150 new distinct items       (66 -> 216)
--
-- Idempotent and safe on both Flyway-only databases and already-seeded databases.
-- Does not alter subtopic slugs or developmental bands; uses safe title + slug lookups
-- with zero hardcoded IDs. Mirrored verbatim at the end of db/03-seed.sql.

DO $$
DECLARE
    v_owner_id   INTEGER;
    v_arith_id   INTEGER;
    v_read_id    INTEGER;
    v_write_id   INTEGER;

    v_q_id       INTEGER;
    v_sub_id     INTEGER;
    v_item       RECORD;
    v_beta       NUMERIC(6,3);
BEGIN
    -- 1. Resolve curriculum owner safely without hardcoded IDs.
    SELECT id INTO v_owner_id FROM users WHERE email = 'sarah@instructor.com' LIMIT 1;
    IF v_owner_id IS NULL THEN
        SELECT id INTO v_owner_id FROM users WHERE email = 'admin@olp.com' LIMIT 1;
    END IF;
    IF v_owner_id IS NULL THEN
        SELECT id INTO v_owner_id FROM users WHERE email = 'curriculum@myslate.internal' LIMIT 1;
    END IF;

    -- 2. Resolve existing K-3 courses by title (no modifications to courses or subtopics).
    SELECT id INTO v_arith_id FROM courses WHERE title = 'K-3 Arithmetic Foundations' AND is_deleted = FALSE LIMIT 1;
    SELECT id INTO v_read_id  FROM courses WHERE title = 'K-3 Reading Foundations'    AND is_deleted = FALSE LIMIT 1;
    SELECT id INTO v_write_id FROM courses WHERE title = 'K-3 Writing Foundations'    AND is_deleted = FALSE LIMIT 1;

    -- 3. K-3 Arithmetic Foundations (+60 new items across all 11 skills).
    IF v_arith_id IS NOT NULL THEN
        IF v_owner_id IS NULL THEN
            SELECT instructor_id INTO v_owner_id FROM courses WHERE id = v_arith_id;
        END IF;

        FOR v_item IN
            SELECT * FROM (VALUES
                -- Counting to 10 (4-5): +5
                ('counting-to-10', 'Counting to 10', 'EASY', 'MULTIPLE_CHOICE',
                 'Count the blocks: # # # # # # #. How many blocks?', '["5","6","7","8"]', '7',
                 'Touch each block once and count: 1, 2, 3, 4, 5, 6, 7.'),
                ('counting-to-10', 'Counting to 10', 'EASY', 'MULTIPLE_CHOICE',
                 'Count the flowers: * * * * * *. How many flowers?', '["4","5","6","7"]', '6',
                 'Point to each flower once and count up to 6.'),
                ('counting-to-10', 'Counting to 10', 'MEDIUM', 'MULTIPLE_CHOICE',
                 'Count the marbles: o o o o o o o o. How many marbles?', '["6","7","8","9"]', '8',
                 'Count every marble once from 1 through 8.'),
                ('counting-to-10', 'Counting to 10', 'EASY', 'MULTIPLE_CHOICE',
                 'Which number comes right after 8?', '["7","8","9","10"]', '9',
                 'Hop forward one number from 8 to reach 9.'),
                ('counting-to-10', 'Counting to 10', 'MEDIUM', 'MULTIPLE_CHOICE',
                 'Which number comes right before 10?', '["7","8","9","10"]', '9',
                 'Step back one number from 10 to reach 9.'),

                -- Comparing Numbers (4-5): +5
                ('number-comparison', 'Comparing Numbers', 'EASY', 'MULTIPLE_CHOICE',
                 'Which number is bigger: 6 or 9?', '["6","9"]', '9',
                 '9 is further along the number line than 6.'),
                ('number-comparison', 'Comparing Numbers', 'EASY', 'MULTIPLE_CHOICE',
                 'Which number is smaller: 7 or 4?', '["4","7"]', '4',
                 '4 has fewer counters than 7.'),
                ('number-comparison', 'Comparing Numbers', 'EASY', 'MULTIPLE_CHOICE',
                 'Which number is bigger: 10 or 7?', '["7","10"]', '10',
                 '10 is more than 7 when you count up.'),
                ('number-comparison', 'Comparing Numbers', 'MEDIUM', 'MULTIPLE_CHOICE',
                 'Which number is smaller: 8 or 5?', '["5","8"]', '5',
                 '5 comes before 8 when counting from 1.'),
                ('number-comparison', 'Comparing Numbers', 'MEDIUM', 'MULTIPLE_CHOICE',
                 'Which number is biggest: 3, 8, or 5?', '["3","5","8"]', '8',
                 'Compare all three on the number line: 8 is farthest right.'),

                -- Single-Digit Addition (4-5): +6
                ('single-digit-addition', 'Single-Digit Addition', 'EASY', 'NUMERICAL',
                 'What is 2 + 3?', NULL, '5',
                 'Start at 2 and count forward 3 hops: 3, 4, 5.'),
                ('single-digit-addition', 'Single-Digit Addition', 'EASY', 'NUMERICAL',
                 'What is 4 + 4?', NULL, '8',
                 'Doubles fact: 4 and 4 together make 8.'),
                ('single-digit-addition', 'Single-Digit Addition', 'EASY', 'NUMERICAL',
                 'What is 1 + 6?', NULL, '7',
                 'Start at 6 and add 1 more hop to get 7.'),
                ('single-digit-addition', 'Single-Digit Addition', 'MEDIUM', 'NUMERICAL',
                 'What is 5 + 5?', NULL, '10',
                 'Two hands of 5 fingers make 10.'),
                ('single-digit-addition', 'Single-Digit Addition', 'MEDIUM', 'NUMERICAL',
                 'What is 7 + 2?', NULL, '9',
                 'Start at 7 and count up 2 hops: 8, 9.'),
                ('single-digit-addition', 'Single-Digit Addition', 'MEDIUM', 'NUMERICAL',
                 'What is 6 + 4?', NULL, '10',
                 '6 and 4 are number partners that make 10.'),

                -- Single-Digit Subtraction (6-7): +6
                ('single-digit-subtraction', 'Single-Digit Subtraction', 'EASY', 'NUMERICAL',
                 'What is 6 - 2?', NULL, '4',
                 'Start at 6 and hop back 2 to 4.'),
                ('single-digit-subtraction', 'Single-Digit Subtraction', 'EASY', 'NUMERICAL',
                 'What is 7 - 4?', NULL, '3',
                 'Take away 4 from 7 to leave 3.'),
                ('single-digit-subtraction', 'Single-Digit Subtraction', 'EASY', 'NUMERICAL',
                 'What is 9 - 5?', NULL, '4',
                 'Count back 5 hops from 9 to reach 4.'),
                ('single-digit-subtraction', 'Single-Digit Subtraction', 'MEDIUM', 'NUMERICAL',
                 'What is 10 - 3?', NULL, '7',
                 'Take 3 away from a ten-frame to leave 7.'),
                ('single-digit-subtraction', 'Single-Digit Subtraction', 'MEDIUM', 'NUMERICAL',
                 'What is 8 - 6?', NULL, '2',
                 'Count up from 6 to 8: 2 hops.'),
                ('single-digit-subtraction', 'Single-Digit Subtraction', 'MEDIUM', 'NUMERICAL',
                 'What is 10 - 8?', NULL, '2',
                 'Count up from 8 to 10: 2 hops.'),

                -- Place Value: Tens & Ones (6-7): +5
                ('place-value-tens-ones', 'Place Value: Tens & Ones', 'EASY', 'NUMERICAL',
                 'How many tens are in 65?', NULL, '6',
                 '65 has 6 ten-rods and 5 one-cubes.'),
                ('place-value-tens-ones', 'Place Value: Tens & Ones', 'EASY', 'NUMERICAL',
                 'How many ones are in 54?', NULL, '4',
                 'The ones digit on the right in 54 is 4.'),
                ('place-value-tens-ones', 'Place Value: Tens & Ones', 'MEDIUM', 'NUMERICAL',
                 'What number has 7 tens and 3 ones?', NULL, '73',
                 '7 tens is 70, plus 3 ones makes 73.'),
                ('place-value-tens-ones', 'Place Value: Tens & Ones', 'MEDIUM', 'NUMERICAL',
                 'What number has 8 tens and 0 ones?', NULL, '80',
                 '8 tens is 80, with 0 extra ones.'),
                ('place-value-tens-ones', 'Place Value: Tens & Ones', 'HARD', 'NUMERICAL',
                 'How many tens are in 91?', NULL, '9',
                 '91 is made of 9 ten-rods and 1 one-cube.'),

                -- 2-Digit Addition with Regrouping (6-7): +6
                ('two-digit-addition-regrouping', '2-Digit Addition with Regrouping', 'EASY', 'NUMERICAL',
                 'What is 19 + 14?', NULL, '33',
                 '9 + 4 = 13 (1 ten and 3 ones). Add the carried ten: 1 + 1 + 1 = 3 tens -> 33.'),
                ('two-digit-addition-regrouping', '2-Digit Addition with Regrouping', 'EASY', 'NUMERICAL',
                 'What is 27 + 16?', NULL, '43',
                 '7 + 6 = 13. Carry 1 ten: 2 + 1 + 1 = 4 tens -> 43.'),
                ('two-digit-addition-regrouping', '2-Digit Addition with Regrouping', 'MEDIUM', 'NUMERICAL',
                 'What is 35 + 29?', NULL, '64',
                 '5 + 9 = 14. Carry 1 ten: 3 + 2 + 1 = 6 tens -> 64.'),
                ('two-digit-addition-regrouping', '2-Digit Addition with Regrouping', 'MEDIUM', 'NUMERICAL',
                 'What is 48 + 25?', NULL, '73',
                 '8 + 5 = 13. Carry 1 ten: 4 + 2 + 1 = 7 tens -> 73.'),
                ('two-digit-addition-regrouping', '2-Digit Addition with Regrouping', 'HARD', 'NUMERICAL',
                 'What is 54 + 38?', NULL, '92',
                 '4 + 8 = 12. Carry 1 ten: 5 + 3 + 1 = 9 tens -> 92.'),
                ('two-digit-addition-regrouping', '2-Digit Addition with Regrouping', 'HARD', 'NUMERICAL',
                 'What is 67 + 26?', NULL, '93',
                 '7 + 6 = 13. Carry 1 ten: 6 + 2 + 1 = 9 tens -> 93.'),

                -- 2-Digit Subtraction with Regrouping (6-7): +6
                ('two-digit-subtraction-regrouping', '2-Digit Subtraction with Regrouping', 'EASY', 'NUMERICAL',
                 'What is 32 - 15?', NULL, '17',
                 'Trade 1 ten so 32 becomes 2 tens and 12 ones: 12 - 5 = 7, 2 - 1 = 1 -> 17.'),
                ('two-digit-subtraction-regrouping', '2-Digit Subtraction with Regrouping', 'EASY', 'NUMERICAL',
                 'What is 45 - 19?', NULL, '26',
                 'Trade 1 ten so 45 becomes 3 tens and 15 ones: 15 - 9 = 6, 3 - 1 = 2 -> 26.'),
                ('two-digit-subtraction-regrouping', '2-Digit Subtraction with Regrouping', 'MEDIUM', 'NUMERICAL',
                 'What is 51 - 26?', NULL, '25',
                 'Trade 1 ten so 51 becomes 4 tens and 11 ones: 11 - 6 = 5, 4 - 2 = 2 -> 25.'),
                ('two-digit-subtraction-regrouping', '2-Digit Subtraction with Regrouping', 'MEDIUM', 'NUMERICAL',
                 'What is 64 - 27?', NULL, '37',
                 'Trade 1 ten: 14 - 7 = 7 ones, 5 - 2 = 3 tens -> 37.'),
                ('two-digit-subtraction-regrouping', '2-Digit Subtraction with Regrouping', 'HARD', 'NUMERICAL',
                 'What is 83 - 38?', NULL, '45',
                 'Trade 1 ten: 13 - 8 = 5 ones, 7 - 3 = 4 tens -> 45.'),
                ('two-digit-subtraction-regrouping', '2-Digit Subtraction with Regrouping', 'HARD', 'NUMERICAL',
                 'What is 92 - 47?', NULL, '45',
                 'Trade 1 ten: 12 - 7 = 5 ones, 8 - 4 = 4 tens -> 45.'),

                -- Subtraction Across Zero (8-9): +5
                ('subtraction-across-zero', 'Subtraction Across Zero', 'EASY', 'NUMERICAL',
                 'What is 100 - 24?', NULL, '76',
                 'Regroup 100 into 9 tens and 10 ones: 10 - 4 = 6, 9 - 2 = 7 -> 76.'),
                ('subtraction-across-zero', 'Subtraction Across Zero', 'MEDIUM', 'NUMERICAL',
                 'What is 105 - 28?', NULL, '77',
                 'Borrow across zero to 9 tens and 15 ones: 15 - 8 = 7, 9 - 2 = 7 -> 77.'),
                ('subtraction-across-zero', 'Subtraction Across Zero', 'MEDIUM', 'NUMERICAL',
                 'What is 200 - 63?', NULL, '137',
                 'Regroup across zero to 1 hundred, 9 tens, 10 ones: 10 - 3 = 7, 9 - 6 = 3, 1 - 0 = 1 -> 137.'),
                ('subtraction-across-zero', 'Subtraction Across Zero', 'HARD', 'NUMERICAL',
                 'What is 302 - 76?', NULL, '226',
                 'Regroup across zero to 2 hundreds, 9 tens, 12 ones: 12 - 6 = 6, 9 - 7 = 2, 2 - 0 = 2 -> 226.'),
                ('subtraction-across-zero', 'Subtraction Across Zero', 'HARD', 'NUMERICAL',
                 'What is 400 - 158?', NULL, '242',
                 'Regroup across zero to 3 hundreds, 9 tens, 10 ones: 10 - 8 = 2, 9 - 5 = 4, 3 - 1 = 2 -> 242.'),

                -- Multiplication as Equal Groups (8-9): +6
                ('multiplication-equal-groups', 'Multiplication as Equal Groups', 'EASY', 'NUMERICAL',
                 'What is 2 x 6?', NULL, '12',
                 '2 equal groups of 6: 6 + 6 = 12.'),
                ('multiplication-equal-groups', 'Multiplication as Equal Groups', 'EASY', 'NUMERICAL',
                 'What is 3 x 5?', NULL, '15',
                 'Skip-count by 5 three times: 5, 10, 15.'),
                ('multiplication-equal-groups', 'Multiplication as Equal Groups', 'MEDIUM', 'NUMERICAL',
                 'What is 4 x 4?', NULL, '16',
                 '4 equal groups of 4: 4 + 4 + 4 + 4 = 16.'),
                ('multiplication-equal-groups', 'Multiplication as Equal Groups', 'MEDIUM', 'NUMERICAL',
                 'What is 6 x 4?', NULL, '24',
                 'Skip-count by 4 six times: 4, 8, 12, 16, 20, 24.'),
                ('multiplication-equal-groups', 'Multiplication as Equal Groups', 'HARD', 'NUMERICAL',
                 'What is 7 x 3?', NULL, '21',
                 '7 equal groups of 3 equals 21.'),
                ('multiplication-equal-groups', 'Multiplication as Equal Groups', 'HARD', 'NUMERICAL',
                 'What is 6 x 5?', NULL, '30',
                 'Skip-count by 5 six times to reach 30.'),

                -- Division as Equal Sharing (8-9): +5
                ('division-equal-sharing', 'Division as Equal Sharing', 'EASY', 'NUMERICAL',
                 'What is 10 / 2?', NULL, '5',
                 'Share 10 items equally into 2 groups: 5 in each group.'),
                ('division-equal-sharing', 'Division as Equal Sharing', 'EASY', 'NUMERICAL',
                 'What is 16 / 4?', NULL, '4',
                 '4 groups of 4 make 16, so 16 / 4 = 4.'),
                ('division-equal-sharing', 'Division as Equal Sharing', 'MEDIUM', 'NUMERICAL',
                 'What is 21 / 3?', NULL, '7',
                 'Share 21 items equally into 3 groups: 7 in each group.'),
                ('division-equal-sharing', 'Division as Equal Sharing', 'HARD', 'NUMERICAL',
                 'What is 24 / 6?', NULL, '4',
                 '6 groups of 4 make 24, so 24 / 6 = 4.'),
                ('division-equal-sharing', 'Division as Equal Sharing', 'HARD', 'NUMERICAL',
                 'What is 30 / 5?', NULL, '6',
                 'Share 30 items equally into 5 groups: 6 in each group.'),

                -- Arithmetic Word Problems (8-9): +5
                ('arithmetic-word-problems', 'Arithmetic Word Problems', 'EASY', 'NUMERICAL',
                 'Lina picked 9 berries and her brother picked 6 more. How many berries do they have altogether?', NULL, '15',
                 'Putting them together means add: 9 + 6 = 15.'),
                ('arithmetic-word-problems', 'Arithmetic Word Problems', 'EASY', 'NUMERICAL',
                 'Noah had 17 crayons and lost 8. How many crayons does he have left?', NULL, '9',
                 'Losing crayons means subtract: 17 - 8 = 9.'),
                ('arithmetic-word-problems', 'Arithmetic Word Problems', 'MEDIUM', 'NUMERICAL',
                 'There are 5 baskets with 4 pears in each basket. How many pears in total?', NULL, '20',
                 'Equal baskets mean multiply: 5 x 4 = 20.'),
                ('arithmetic-word-problems', 'Arithmetic Word Problems', 'MEDIUM', 'NUMERICAL',
                 'There are 24 stickers shared equally among 4 friends. How many stickers does each friend get?', NULL, '6',
                 'Sharing equally means divide: 24 / 4 = 6.'),
                ('arithmetic-word-problems', 'Arithmetic Word Problems', 'HARD', 'NUMERICAL',
                 'Priya collected 18 shells and gave 9 to her cousin. How many shells are left?', NULL, '9',
                 'Giving away means subtract: 18 - 9 = 9.')
            ) AS v26a(slug, topic, difficulty, qtype, qtext, options_json, correct_answer, explanation)
        LOOP
            SELECT id INTO v_sub_id FROM subtopics WHERE course_id = v_arith_id AND slug = v_item.slug LIMIT 1;
            IF v_sub_id IS NOT NULL THEN
                SELECT id INTO v_q_id
                FROM questions
                WHERE course_id = v_arith_id AND question_text = v_item.qtext
                LIMIT 1;

                IF v_q_id IS NULL THEN
                    INSERT INTO questions (
                        course_id, created_by, question_text, question_type, options_json,
                        correct_answer, default_marks, negative_marks, numerical_tolerance,
                        requires_manual_grading, topic, difficulty, explanation,
                        is_bank_question, origin, is_latest
                    ) VALUES (
                        v_arith_id, v_owner_id, v_item.qtext, v_item.qtype, v_item.options_json,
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
            END IF;
        END LOOP;
    END IF;

    -- 4. K-3 Reading Foundations (+50 new items across all 6 skills).
    IF v_read_id IS NOT NULL THEN
        IF v_owner_id IS NULL THEN
            SELECT instructor_id INTO v_owner_id FROM courses WHERE id = v_read_id;
        END IF;

        FOR v_item IN
            SELECT * FROM (VALUES
                -- Letter Sounds (4-5): +8
                ('letter-sounds', 'Letter Sounds', 'EASY', 'Read aloud: "mat"', 'mat', 'Blend m-a-t smoothly from left to right.'),
                ('letter-sounds', 'Letter Sounds', 'EASY', 'Read aloud: "sit"', 'sit', 'Start with /s/, short i, and end with /t/.'),
                ('letter-sounds', 'Letter Sounds', 'EASY', 'Read aloud: "mop"', 'mop', 'Blend m-o-p slowly to hear every sound.'),
                ('letter-sounds', 'Letter Sounds', 'EASY', 'Read aloud: "fin"', 'fin', 'Soft /f/ at the start, short i, then /n/.'),
                ('letter-sounds', 'Letter Sounds', 'EASY', 'Read aloud: "log"', 'log', 'Stretch l-o-g together smoothly.'),
                ('letter-sounds', 'Letter Sounds', 'EASY', 'Read aloud: "cup"', 'cup', 'Hard /k/ sound for c, short u, then /p/.'),
                ('letter-sounds', 'Letter Sounds', 'EASY', 'Read aloud: "bed"', 'bed', 'Start with /b/, short e, and end with /d/.'),
                ('letter-sounds', 'Letter Sounds', 'EASY', 'Read aloud: "hat"', 'hat', 'Blow a soft /h/, add short a, then /t/.'),

                -- CVC Short Vowels (4-5): +9
                ('cvc-short-vowels', 'CVC Short Vowels', 'EASY', 'Read aloud: "pan"', 'pan', 'Short a sound in the middle: p-a-n.'),
                ('cvc-short-vowels', 'CVC Short Vowels', 'EASY', 'Read aloud: "pig"', 'pig', 'Short i sound in the middle: p-i-g.'),
                ('cvc-short-vowels', 'CVC Short Vowels', 'EASY', 'Read aloud: "bug"', 'bug', 'Short u sound in the middle: b-u-g.'),
                ('cvc-short-vowels', 'CVC Short Vowels', 'EASY', 'Read aloud: "dog"', 'dog', 'Short o sound in the middle: d-o-g.'),
                ('cvc-short-vowels', 'CVC Short Vowels', 'EASY', 'Read aloud: "hen"', 'hen', 'Short e sound in the middle: h-e-n.'),
                ('cvc-short-vowels', 'CVC Short Vowels', 'MEDIUM', 'Read aloud: "fox"', 'fox', 'Short o in the middle and /ks/ for x at the end.'),
                ('cvc-short-vowels', 'CVC Short Vowels', 'MEDIUM', 'Read aloud: "web"', 'web', 'Short e sound between w and b: w-e-b.'),
                ('cvc-short-vowels', 'CVC Short Vowels', 'MEDIUM', 'Read aloud: "lid"', 'lid', 'Short i sound between l and d: l-i-d.'),
                ('cvc-short-vowels', 'CVC Short Vowels', 'MEDIUM', 'Read aloud: "tub"', 'tub', 'Short u sound between t and b: t-u-b.'),

                -- Silent-E Words (6-7): +9
                ('silent-e-words', 'Silent-E Words', 'MEDIUM', 'Read aloud: "bike"', 'bike', 'Silent e makes i say its long name: b-i-k-e.'),
                ('silent-e-words', 'Silent-E Words', 'MEDIUM', 'Read aloud: "kite"', 'kite', 'Silent e at the end makes i say its name.'),
                ('silent-e-words', 'Silent-E Words', 'MEDIUM', 'Read aloud: "home"', 'home', 'Silent e makes o say its long name: home.'),
                ('silent-e-words', 'Silent-E Words', 'MEDIUM', 'Read aloud: "note"', 'note', 'Silent e helps o say its long name.'),
                ('silent-e-words', 'Silent-E Words', 'MEDIUM', 'Read aloud: "tube"', 'tube', 'Silent e makes u say its long name.'),
                ('silent-e-words', 'Silent-E Words', 'MEDIUM', 'Read aloud: "lake"', 'lake', 'Silent e helps a say its long name: lake.'),
                ('silent-e-words', 'Silent-E Words', 'HARD', 'Read aloud: "pine"', 'pine', 'Silent e turns short i into long i.'),
                ('silent-e-words', 'Silent-E Words', 'HARD', 'Read aloud: "rope"', 'rope', 'Silent e turns short o into long o.'),
                ('silent-e-words', 'Silent-E Words', 'HARD', 'Read aloud: "cube"', 'cube', 'Silent e gives u its long vowel sound.'),

                -- Digraphs (sh, th, ch) (6-7): +8
                ('digraphs-sh-th-ch', 'Digraphs (sh, th, ch)', 'MEDIUM', 'Read aloud: "chin"', 'chin', 'c and h team up to say /ch/.'),
                ('digraphs-sh-th-ch', 'Digraphs (sh, th, ch)', 'MEDIUM', 'Read aloud: "chat"', 'chat', 'Start with /ch/, then blend a-t.'),
                ('digraphs-sh-th-ch', 'Digraphs (sh, th, ch)', 'MEDIUM', 'Read aloud: "dish"', 'dish', 's and h team up to say /sh/ at the end.'),
                ('digraphs-sh-th-ch', 'Digraphs (sh, th, ch)', 'MEDIUM', 'Read aloud: "wish"', 'wish', 'Short i followed by the /sh/ team.'),
                ('digraphs-sh-th-ch', 'Digraphs (sh, th, ch)', 'MEDIUM', 'Read aloud: "bath"', 'bath', 't and h team up to say /th/ at the end.'),
                ('digraphs-sh-th-ch', 'Digraphs (sh, th, ch)', 'MEDIUM', 'Read aloud: "math"', 'math', 'Blend m-a with the /th/ digraph.'),
                ('digraphs-sh-th-ch', 'Digraphs (sh, th, ch)', 'HARD', 'Read aloud: "shed"', 'shed', 'Start with /sh/, then short e and /d/.'),
                ('digraphs-sh-th-ch', 'Digraphs (sh, th, ch)', 'HARD', 'Read aloud: "path"', 'path', 't and h say /th/ together at the end.'),

                -- Vowel Teams (oa, ee, ea) (8-9): +8
                ('vowel-teams', 'Vowel Teams (oa, ee, ea)', 'MEDIUM', 'Read aloud: "rain"', 'rain', 'ai teams up to say the long a sound.'),
                ('vowel-teams', 'Vowel Teams (oa, ee, ea)', 'MEDIUM', 'Read aloud: "coat"', 'coat', 'oa teams up to say the long o sound.'),
                ('vowel-teams', 'Vowel Teams (oa, ee, ea)', 'MEDIUM', 'Read aloud: "tree"', 'tree', 'ee teams up to say the long e sound.'),
                ('vowel-teams', 'Vowel Teams (oa, ee, ea)', 'HARD', 'Read aloud: "leaf"', 'leaf', 'ea teams up to say the long e sound.'),
                ('vowel-teams', 'Vowel Teams (oa, ee, ea)', 'HARD', 'Read aloud: "road"', 'road', 'oa says long o between r and d.'),
                ('vowel-teams', 'Vowel Teams (oa, ee, ea)', 'HARD', 'Read aloud: "feet"', 'feet', 'ee makes the long e sound in the middle.'),
                ('vowel-teams', 'Vowel Teams (oa, ee, ea)', 'HARD', 'Read aloud: "play"', 'play', 'ay says long a at the end of a word.'),
                ('vowel-teams', 'Vowel Teams (oa, ee, ea)', 'HARD', 'Read aloud: "read"', 'read', 'ea says the long e sound here.'),

                -- Reading Fluency (8-9): +8
                ('reading-fluency', 'Reading Fluency', 'MEDIUM', 'Read aloud: "sleep"', 'sleep', 'Blend sl, then ee says long e, ending with /p/.'),
                ('reading-fluency', 'Reading Fluency', 'MEDIUM', 'Read aloud: "train"', 'train', 'Blend tr with the long a vowel team ai.'),
                ('reading-fluency', 'Reading Fluency', 'MEDIUM', 'Read aloud: "smile"', 'smile', 'Blend sm, and silent e makes i long.'),
                ('reading-fluency', 'Reading Fluency', 'HARD', 'Read aloud: "light"', 'light', 'igh says the long i sound.'),
                ('reading-fluency', 'Reading Fluency', 'HARD', 'Read aloud: "night"', 'night', 'n plus the long i team igh and /t/.'),
                ('reading-fluency', 'Reading Fluency', 'HARD', 'Read aloud: "cloud"', 'cloud', 'Blend cl with the ou sound and /d/.'),
                ('reading-fluency', 'Reading Fluency', 'HARD', 'Read aloud: "peach"', 'peach', 'ea says long e and ch ends the word.'),
                ('reading-fluency', 'Reading Fluency', 'HARD', 'Read aloud: "dream"', 'dream', 'Blend dr with the long e team ea and /m/.')
            ) AS v26r(slug, topic, difficulty, qtext, correct_answer, explanation)
        LOOP
            SELECT id INTO v_sub_id FROM subtopics WHERE course_id = v_read_id AND slug = v_item.slug LIMIT 1;
            IF v_sub_id IS NOT NULL THEN
                SELECT id INTO v_q_id
                FROM questions
                WHERE course_id = v_read_id AND question_text = v_item.qtext
                LIMIT 1;

                IF v_q_id IS NULL THEN
                    INSERT INTO questions (
                        course_id, created_by, question_text, question_type,
                        correct_answer, default_marks, negative_marks, numerical_tolerance,
                        requires_manual_grading, topic, difficulty, explanation,
                        is_bank_question, origin, is_latest
                    ) VALUES (
                        v_read_id, v_owner_id, v_item.qtext, 'SHORT_ANSWER',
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
            END IF;
        END LOOP;
    END IF;

    -- 5. K-3 Writing Foundations (+40 new items across all 5 skills; covers all a-z and 0-9 cues).
    IF v_write_id IS NOT NULL THEN
        IF v_owner_id IS NULL THEN
            SELECT instructor_id INTO v_owner_id FROM courses WHERE id = v_write_id;
        END IF;

        FOR v_item IN
            SELECT * FROM (VALUES
                -- Letter Tracing b/d (4-5): +8 (b/d reversals + digits 0-3)
                ('letter-tracing-bd', 'Letter Tracing b/d', 'EASY', 'Trace b and spell: bed', 'bed', 'b starts with the tall bat down, then the round ball to the right; d at the end curves left first.'),
                ('letter-tracing-bd', 'Letter Tracing b/d', 'EASY', 'Trace d and spell: dad', 'dad', 'd starts with the round curve on the left, then climbs up into a tall stick.'),
                ('letter-tracing-bd', 'Letter Tracing b/d', 'EASY', 'Trace b and spell: bus', 'bus', 'Draw the tall stick down first for b, bounce right, then add u and s.'),
                ('letter-tracing-bd', 'Letter Tracing b/d', 'EASY', 'Trace d and spell: dig', 'dig', 'Make the round curve to the left first for d, then the tall stick down.'),
                ('letter-tracing-bd', 'Letter Tracing b/d', 'EASY', 'Trace 0 and write: 0', '0', 'Start at the top and curve smoothly all the way around to close 0.'),
                ('letter-tracing-bd', 'Letter Tracing b/d', 'EASY', 'Trace 1 and write: 1', '1', 'Draw one straight line down from top to bottom for 1.'),
                ('letter-tracing-bd', 'Letter Tracing b/d', 'EASY', 'Trace 2 and write: 2', '2', 'Curve up and right, slant down left, then slide flat across the bottom.'),
                ('letter-tracing-bd', 'Letter Tracing b/d', 'EASY', 'Trace 3 and write: 3', '3', 'Make a small bump to the right, then another small bump right beneath it.'),

                -- Letter Tracing p/q (4-5): +10 (p/q reversals + digits 4-9)
                ('letter-tracing-pq', 'Letter Tracing p/q', 'EASY', 'Trace p and spell: pig', 'pig', 'p drops down first, then hops around to the right before i and g.'),
                ('letter-tracing-pq', 'Letter Tracing p/q', 'EASY', 'Trace q and spell: quiz', 'quiz', 'q curves left first, then drops straight down; u always follows q.'),
                ('letter-tracing-pq', 'Letter Tracing p/q', 'EASY', 'Trace p and spell: pot', 'pot', 'Start p with the straight line down, bounce right, then add o and t.'),
                ('letter-tracing-pq', 'Letter Tracing p/q', 'MEDIUM', 'Trace q and spell: quack', 'quack', 'q curves left then drops down; qu says /kw/ and ck ends with /k/.'),
                ('letter-tracing-pq', 'Letter Tracing p/q', 'EASY', 'Trace 4 and write: 4', '4', 'Draw down, slide right, then pull a tall straight line down for 4.'),
                ('letter-tracing-pq', 'Letter Tracing p/q', 'EASY', 'Trace 5 and write: 5', '5', 'Short line down, round belly to the right, then add a flat hat on top.'),
                ('letter-tracing-pq', 'Letter Tracing p/q', 'EASY', 'Trace 6 and write: 6', '6', 'Slide down on a curve and tuck a small round loop at the bottom.'),
                ('letter-tracing-pq', 'Letter Tracing p/q', 'EASY', 'Trace 7 and write: 7', '7', 'Slide flat across the top, then slant down to the bottom left.'),
                ('letter-tracing-pq', 'Letter Tracing p/q', 'MEDIUM', 'Trace 8 and write: 8', '8', 'Make an s-curve down, then loop right back up to close the top.'),
                ('letter-tracing-pq', 'Letter Tracing p/q', 'MEDIUM', 'Trace 9 and write: 9', '9', 'Draw a small circle at the top left, then drop straight down.'),

                -- CVC Spelling (6-7): +9 (letters g, j, m, n, r, v, x, y, z)
                ('cvc-spelling', 'CVC Spelling', 'EASY', 'Trace g and spell: gum', 'gum', 'g curves left like a circle, then drops into a hook below the line: g-u-m.'),
                ('cvc-spelling', 'CVC Spelling', 'EASY', 'Trace j and spell: jam', 'jam', 'j drops straight down and hooks left with a little dot on top: j-a-m.'),
                ('cvc-spelling', 'CVC Spelling', 'EASY', 'Trace m and spell: map', 'map', 'm goes down, bounces up over one hump, then one more hump: m-a-p.'),
                ('cvc-spelling', 'CVC Spelling', 'EASY', 'Trace n and spell: net', 'net', 'n goes straight down and bounces over one smooth hump: n-e-t.'),
                ('cvc-spelling', 'CVC Spelling', 'MEDIUM', 'Trace r and spell: rug', 'rug', 'r goes straight down, then makes a little arch at the top right: r-u-g.'),
                ('cvc-spelling', 'CVC Spelling', 'MEDIUM', 'Trace v and spell: van', 'van', 'v slants down to a sharp point and slants right back up: v-a-n.'),
                ('cvc-spelling', 'CVC Spelling', 'MEDIUM', 'Trace x and spell: box', 'box', 'x crosses two slanting lines; listen for /ks/ at the end of box.'),
                ('cvc-spelling', 'CVC Spelling', 'MEDIUM', 'Trace y and spell: yak', 'yak', 'y slants down to meet, then slides into a long tail left: y-a-k.'),
                ('cvc-spelling', 'CVC Spelling', 'MEDIUM', 'Trace z and spell: zip', 'zip', 'z slides right, slants down left, and slides right again: z-i-p.'),

                -- Phonetic Spelling (6-7): +7 (digraphs & phonetic cues: c, e, f, i, o, s, w)
                ('phonetic-spelling', 'Phonetic Spelling', 'MEDIUM', 'Trace c and spell: chip', 'chip', 'c opens to the right like half a circle; ch says /ch/ at the start.'),
                ('phonetic-spelling', 'Phonetic Spelling', 'MEDIUM', 'Trace e and spell: elf', 'elf', 'e slides across the middle, then loops up and around: e-l-f.'),
                ('phonetic-spelling', 'Phonetic Spelling', 'MEDIUM', 'Trace f and spell: fish', 'fish', 'f hooks over at the top, drops down, and crosses middle; sh says /sh/.'),
                ('phonetic-spelling', 'Phonetic Spelling', 'MEDIUM', 'Trace i and spell: inch', 'inch', 'i is one short line down with a tiny dot above; ch ends the word.'),
                ('phonetic-spelling', 'Phonetic Spelling', 'HARD', 'Trace o and spell: owl', 'owl', 'o curves smoothly all the way around to close; ow says /ou/.'),
                ('phonetic-spelling', 'Phonetic Spelling', 'HARD', 'Trace s and spell: shell', 'shell', 's snakes smoothly left then right; sh says /sh/ and double ll ends it.'),
                ('phonetic-spelling', 'Phonetic Spelling', 'HARD', 'Trace w and spell: whip', 'whip', 'w goes down-up-down-up; wh teams up to say /w/ at the start.'),

                -- Silent-E Spelling (8-9): +6 (letters a, h, k, l, t, u)
                ('silent-e-spelling', 'Silent-E Spelling', 'MEDIUM', 'Trace a and spell: ape', 'ape', 'a curves round left with a short stick on the right; silent e makes a long.'),
                ('silent-e-spelling', 'Silent-E Spelling', 'MEDIUM', 'Trace h and spell: hive', 'hive', 'h drops a tall stick down and hops over one hump; silent e makes i long.'),
                ('silent-e-spelling', 'Silent-E Spelling', 'HARD', 'Trace k and spell: kite', 'kite', 'k drops a tall stick, then kicks in and out low; silent e makes i long.'),
                ('silent-e-spelling', 'Silent-E Spelling', 'HARD', 'Trace l and spell: lake', 'lake', 'l is one tall straight stick down; silent e helps a say its name.'),
                ('silent-e-spelling', 'Silent-E Spelling', 'HARD', 'Trace t and spell: tape', 'tape', 't drops a tall stick with a short bar across; silent e makes a long.'),
                ('silent-e-spelling', 'Silent-E Spelling', 'HARD', 'Trace u and spell: use', 'use', 'u dips round and down with a short stick on the right; silent e makes u long.')
            ) AS v26w(slug, topic, difficulty, qtext, correct_answer, explanation)
        LOOP
            SELECT id INTO v_sub_id FROM subtopics WHERE course_id = v_write_id AND slug = v_item.slug LIMIT 1;
            IF v_sub_id IS NOT NULL THEN
                SELECT id INTO v_q_id
                FROM questions
                WHERE course_id = v_write_id AND question_text = v_item.qtext
                LIMIT 1;

                IF v_q_id IS NULL THEN
                    INSERT INTO questions (
                        course_id, created_by, question_text, question_type,
                        correct_answer, default_marks, negative_marks, numerical_tolerance,
                        requires_manual_grading, topic, difficulty, explanation,
                        is_bank_question, origin, is_latest
                    ) VALUES (
                        v_write_id, v_owner_id, v_item.qtext, 'SHORT_ANSWER',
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
            END IF;
        END LOOP;
    END IF;
END $$;

-- Demo family: one parent, three children and two weeks of practice, so every screen has something to show.
-- Rebuilt from scratch on each run, which also clears anything visitors changed. Touches only this account.
-- Run by DemoFamilyService when DEMO_DATA_ENABLED=true, and mirrored at the end of db/03-seed.sql.
INSERT INTO users (name, email, email_verified, password_hash, role, account_status)
VALUES ('Demo Parent', 'demo.parent@myslate.example', TRUE, '!demo-no-password', 'parent', 'active')
ON CONFLICT (email) DO NOTHING;

DELETE FROM child_profiles
WHERE parent_id = (SELECT id FROM users WHERE email = 'demo.parent@myslate.example');

INSERT INTO parental_consents (parent_id, policy_version, method, status, granted_at)
SELECT id, '2026-12-25', 'IN_APP', 'GRANTED', NOW() FROM users WHERE email = 'demo.parent@myslate.example'
ON CONFLICT DO NOTHING;

INSERT INTO child_profiles (parent_id, nickname, age_band, avatar_key, daily_goal_minutes)
SELECT u.id, v.nickname, v.age_band, v.avatar_key, v.goal
FROM users u
CROSS JOIN (VALUES ('Mia', '6-7', 'owl', 10), ('Leo', '4-5', 'dino', 10), ('Zara', '8-9', 'fox', 15))
    AS v(nickname, age_band, avatar_key, goal)
WHERE u.email = 'demo.parent@myslate.example';

INSERT INTO student_subtopic_mastery
    (child_profile_id, subtopic_id, theta, attempts, correct_count, half_life_days,
     last_seen_at, last_correct_at, consecutive_misses, consecutive_correct, last_response_seconds)
SELECT c.id, s.id, v.theta, v.attempts, v.correct, 3.000,
       NOW() - v.days_ago * INTERVAL '1 day', NOW() - v.days_ago * INTERVAL '1 day', v.misses, v.streak, 9
FROM (VALUES
    ('Mia',  'counting-to-10',                    0.900, 12, 12, 0, 6, 9),
    ('Mia',  'single-digit-addition',             0.640, 14, 12, 0, 4, 3),
    ('Mia',  'single-digit-subtraction',          0.310, 11,  8, 0, 2, 1),
    ('Mia',  'two-digit-subtraction-regrouping', -0.420,  7,  2, 2, 0, 0),
    ('Mia',  'cvc-short-vowels',                  0.550, 10,  9, 0, 5, 4),
    ('Mia',  'silent-e-words',                   -0.120,  6,  3, 1, 0, 0),
    ('Mia',  'letter-tracing-bd',                 0.380,  8,  7, 0, 3, 2),
    ('Leo',  'counting-to-10',                    0.350,  9,  7, 0, 3, 1),
    ('Leo',  'number-comparison',                -0.200,  5,  2, 1, 0, 1),
    ('Leo',  'letter-sounds',                     0.280,  8,  6, 0, 2, 2),
    ('Leo',  'letter-tracing-bd',                -0.350,  6,  2, 2, 0, 1),
    ('Zara', 'two-digit-addition-regrouping',     0.880, 15, 14, 0, 7, 5),
    ('Zara', 'multiplication-equal-groups',       0.420, 12,  9, 0, 3, 0),
    ('Zara', 'subtraction-across-zero',          -0.180,  8,  4, 1, 0, 1),
    ('Zara', 'vowel-teams',                       0.500, 11,  9, 0, 4, 2),
    ('Zara', 'silent-e-spelling',                 0.300,  9,  7, 0, 2, 3)
) AS v(nickname, slug, theta, attempts, correct, misses, streak, days_ago)
JOIN users u ON u.email = 'demo.parent@myslate.example'
JOIN child_profiles c ON c.parent_id = u.id AND c.nickname = v.nickname
JOIN courses co ON co.title LIKE 'K-3 %' AND co.is_deleted = FALSE
JOIN subtopics s ON s.course_id = co.id AND s.slug = v.slug;

INSERT INTO mastery_snapshots
    (child_profile_id, subtopic_id, course_id, theta_before, theta_after, delta_theta, source, response_seconds, created_at)
SELECT m.child_profile_id, m.subtopic_id, s.course_id,
       m.theta - 0.060 * (d.day + 1), m.theta - 0.060 * d.day, 0.060, 'PRACTICE', 9,
       NOW() - d.day * INTERVAL '1 day'
FROM student_subtopic_mastery m
JOIN child_profiles c ON c.id = m.child_profile_id
JOIN users u ON u.id = c.parent_id AND u.email = 'demo.parent@myslate.example'
JOIN subtopics s ON s.id = m.subtopic_id
JOIN (VALUES ('Mia', 0), ('Mia', 1), ('Mia', 2), ('Mia', 3), ('Mia', 6), ('Leo', 1), ('Leo', 2),
             ('Zara', 0), ('Zara', 1), ('Zara', 2), ('Zara', 3), ('Zara', 4), ('Zara', 5), ('Zara', 9))
    AS d(nickname, day) ON d.nickname = c.nickname;

INSERT INTO child_safety_events (child_profile_id, category, source, created_at)
SELECT c.id, 'PERSONAL_INFO', 'WRITING_INPUT', NOW() - INTERVAL '1 day'
FROM child_profiles c JOIN users u ON u.id = c.parent_id
WHERE u.email = 'demo.parent@myslate.example' AND c.nickname = 'Leo';

-- A family plan bought through the simulated checkout, with two receipts to look at.
DELETE FROM family_payments WHERE parent_id = (SELECT id FROM users WHERE email = 'demo.parent@myslate.example');
DELETE FROM family_subscriptions WHERE parent_id = (SELECT id FROM users WHERE email = 'demo.parent@myslate.example');

INSERT INTO family_subscriptions
    (parent_id, plan_code, status, price_amount, currency, provider, provider_subscription_id, current_period_start, current_period_end, payment_method)
SELECT id, 'FAMILY_MONTHLY', 'ACTIVE', 799.00, 'INR', 'SIMULATED', 'SIM-DEMO-PLAN',
       NOW() - INTERVAL '9 days', NOW() - INTERVAL '9 days' + INTERVAL '1 month', 'TEST_UPI'
FROM users WHERE email = 'demo.parent@myslate.example';

INSERT INTO family_payments
    (parent_id, subscription_id, reference, method, status, amount, period_start, period_end, created_at)
SELECT f.parent_id, f.id, v.reference, 'TEST_UPI', 'SUCCEEDED', f.price_amount,
       f.current_period_start - v.months_ago * INTERVAL '1 month',
       f.current_period_start - v.months_ago * INTERVAL '1 month' + INTERVAL '1 month',
       f.current_period_start - v.months_ago * INTERVAL '1 month'
FROM family_subscriptions f
JOIN users u ON u.id = f.parent_id AND u.email = 'demo.parent@myslate.example'
CROSS JOIN (VALUES ('SIM-DEMO-0001', 1), ('SIM-DEMO-0002', 0)) AS v(reference, months_ago);

-- Development only: the demo parent shares the seed password documented at the top of this file.
UPDATE users SET password_hash = '$2a$10$h1etqUgZ1ZJs7/mhkvvd3eTR1DPRhpLUW4DmQxQiYpxVVCDMzL8tW'
WHERE email = 'demo.parent@myslate.example';
