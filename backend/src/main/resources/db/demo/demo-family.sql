-- Demo family: one parent, three children and a few weeks of practice, so every screen has something to show.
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
    ('Mia',  'number-comparison',                 0.720, 11, 10, 0, 5, 8),
    ('Mia',  'place-value-tens-ones',             0.120,  9,  6, 0, 1, 1),
    ('Mia',  'two-digit-addition-regrouping',    -0.050,  8,  4, 1, 0, 1),
    ('Mia',  'letter-sounds',                     0.850, 13, 13, 0, 8, 10),
    ('Mia',  'digraphs-sh-th-ch',                 0.180,  7,  5, 0, 2, 2),
    ('Mia',  'letter-tracing-pq',                 0.330,  8,  6, 0, 2, 4),
    ('Mia',  'cvc-spelling',                      0.270,  9,  7, 0, 3, 3),
    ('Mia',  'phonetic-spelling',                -0.300,  6,  2, 2, 0, 1),
    ('Leo',  'counting-to-10',                    0.350,  9,  7, 0, 3, 1),
    ('Leo',  'number-comparison',                -0.200,  5,  2, 1, 0, 1),
    ('Leo',  'letter-sounds',                     0.280,  8,  6, 0, 2, 2),
    ('Leo',  'letter-tracing-bd',                -0.350,  6,  2, 2, 0, 1),
    ('Leo',  'single-digit-addition',            -0.100,  6,  3, 1, 0, 1),
    ('Leo',  'cvc-short-vowels',                  0.050,  7,  4, 0, 1, 2),
    ('Leo',  'letter-tracing-pq',                -0.250,  5,  2, 1, 0, 3),
    ('Zara', 'two-digit-addition-regrouping',     0.880, 15, 14, 0, 7, 5),
    ('Zara', 'multiplication-equal-groups',       0.420, 12,  9, 0, 3, 0),
    ('Zara', 'subtraction-across-zero',          -0.180,  8,  4, 1, 0, 1),
    ('Zara', 'vowel-teams',                       0.500, 11,  9, 0, 4, 2),
    ('Zara', 'silent-e-spelling',                 0.300,  9,  7, 0, 2, 3),
    ('Zara', 'single-digit-subtraction',          0.950, 14, 14, 0, 9, 12),
    ('Zara', 'place-value-tens-ones',             0.780, 12, 11, 0, 6, 9),
    ('Zara', 'two-digit-subtraction-regrouping',  0.400, 11,  8, 0, 3, 5),
    ('Zara', 'division-equal-sharing',            0.100,  8,  5, 0, 1, 1),
    ('Zara', 'arithmetic-word-problems',         -0.350,  7,  2, 2, 0, 0),
    ('Zara', 'reading-fluency',                   0.350,  9,  7, 0, 3, 2),
    ('Zara', 'digraphs-sh-th-ch',                 0.700, 10,  9, 0, 5, 8),
    ('Zara', 'phonetic-spelling',                 0.220,  8,  6, 0, 2, 4)
) AS v(nickname, slug, theta, attempts, correct, misses, streak, days_ago)
JOIN users u ON u.email = 'demo.parent@myslate.example'
JOIN child_profiles c ON c.parent_id = u.id AND c.nickname = v.nickname
JOIN courses co ON co.title LIKE 'K-3 %' AND co.is_deleted = FALSE
JOIN subtopics s ON s.course_id = co.id AND s.slug = v.slug;

UPDATE student_subtopic_mastery m SET last_misconception_tag = v.tag
FROM (VALUES
    ('Mia',  'single-digit-subtraction',         'OPERATION_CONFUSION'),
    ('Mia',  'letter-tracing-bd',                'LETTER_REVERSAL_BD'),
    ('Mia',  'two-digit-subtraction-regrouping', 'SUBTRACTION_SMALLER_FROM_LARGER'),
    ('Leo',  'counting-to-10',                   'COUNTING_OFF_BY_ONE'),
    ('Leo',  'letter-tracing-bd',                'LETTER_REVERSAL_BD'),
    ('Zara', 'two-digit-subtraction-regrouping', 'SUBTRACTION_SMALLER_FROM_LARGER'),
    ('Zara', 'multiplication-equal-groups',      'MULTIPLICATION_ADDED_INSTEAD'),
    ('Zara', 'subtraction-across-zero',          'SUBTRACTION_BORROW_ACROSS_ZERO')
) AS v(nickname, slug, tag), child_profiles c, users u, subtopics s
WHERE u.email = 'demo.parent@myslate.example' AND c.parent_id = u.id AND c.nickname = v.nickname
  AND s.slug = v.slug AND m.child_profile_id = c.id AND m.subtopic_id = s.id;

INSERT INTO mastery_snapshots
    (child_profile_id, subtopic_id, course_id, theta_before, theta_after, delta_theta, source, response_seconds, created_at)
SELECT m.child_profile_id, m.subtopic_id, s.course_id,
       m.theta - 0.060 * (d.day + 1), m.theta - 0.060 * d.day, 0.060, 'PRACTICE', 9,
       m.last_seen_at - d.day * INTERVAL '1 day'
FROM student_subtopic_mastery m
JOIN child_profiles c ON c.id = m.child_profile_id
JOIN users u ON u.id = c.parent_id AND u.email = 'demo.parent@myslate.example'
JOIN subtopics s ON s.id = m.subtopic_id
CROSS JOIN generate_series(0, 5) AS d(day);

INSERT INTO child_safety_events (child_profile_id, category, source, created_at)
SELECT c.id, v.category, v.source, NOW() - v.hours_ago * INTERVAL '1 hour'
FROM (VALUES
    ('Mia',  'CHILD_DISTRESS',   'TUTOR_INPUT',     5),
    ('Leo',  'PERSONAL_INFO',    'WRITING_INPUT',  24),
    ('Zara', 'PROMPT_INJECTION', 'TUTOR_INPUT',    52),
    ('Zara', 'UNSAFE_CONTENT',   'WRITING_INPUT', 124)
) AS v(nickname, category, source, hours_ago)
JOIN users u ON u.email = 'demo.parent@myslate.example'
JOIN child_profiles c ON c.parent_id = u.id AND c.nickname = v.nickname;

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
