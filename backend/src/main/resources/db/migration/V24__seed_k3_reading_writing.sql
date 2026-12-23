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
