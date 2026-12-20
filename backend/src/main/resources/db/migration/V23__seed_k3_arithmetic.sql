-- Option B (Phase 4 prerequisite): Seed K-3 Arithmetic Foundations course with
-- developmental bands (4-5 / 6-7 / 8-9), parent_id prerequisite links for the
-- remediation ladder, co-occurrence priors, and tagged practice questions.
--
-- Idempotent and safe on both empty Flyway-only databases and already-seeded
-- databases (no hardcoded user/course/subtopic/question IDs).
-- Mirrored into db/03-seed.sql.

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
    -- 1. Resolve curriculum owner (prefer existing seeded instructor/admin; otherwise create non-login owner).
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

    -- 2. Resolve or create the published free K-3 Arithmetic course.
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

    -- 3. Banded subtopics with parent_id prerequisite links for the remediation ladder.
    -- Band 4-5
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

    -- Band 6-7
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

    -- Band 8-9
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

    -- 4. Co-occurrence priors (complementary prerequisite hints, strictly a < b).
    INSERT INTO subtopic_cooccurrence (subtopic_a_id, subtopic_b_id, score)
    VALUES
        (LEAST(s_place, s_sub2), GREATEST(s_place, s_sub2), 0.8500),
        (LEAST(s_place, s_add2), GREATEST(s_place, s_add2), 0.8500),
        (LEAST(s_add2,  s_sub2), GREATEST(s_add2,  s_sub2), 0.7000),
        (LEAST(s_add2,  s_word), GREATEST(s_add2,  s_word), 0.6500),
        (LEAST(s_mul,   s_div),  GREATEST(s_mul,   s_div),  0.8000)
    ON CONFLICT (subtopic_a_id, subtopic_b_id) DO NOTHING;

    -- 5. Tagged practice questions (4 per atomic skill = 44 auto-gradable items).
    FOR v_item IN
        SELECT * FROM (VALUES
            -- Counting to 10 (4-5)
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

            -- Comparing Numbers (4-5)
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

            -- Single-Digit Addition (4-5)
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

            -- Single-Digit Subtraction (6-7)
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

            -- Place Value: Tens & Ones (6-7)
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

            -- 2-Digit Addition with Regrouping (6-7)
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

            -- 2-Digit Subtraction with Regrouping (6-7)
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

            -- Subtraction Across Zero (8-9)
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

            -- Multiplication as Equal Groups (8-9)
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

            -- Division as Equal Sharing (8-9)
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

            -- Arithmetic Word Problems (8-9)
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
