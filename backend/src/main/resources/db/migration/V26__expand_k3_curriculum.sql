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
