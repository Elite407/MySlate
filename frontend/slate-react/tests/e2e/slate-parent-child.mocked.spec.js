import { test, expect } from '@playwright/test';

const BASE_URL = process.env.PLAYWRIGHT_BASE_URL || 'http://localhost:3000';

test.describe('Option B Parent -> Child Slate UI (mocked API)', () => {
  test('parent launches child, completes scaffold + probe + easy-win, views mastery & safety alert', async ({ page }) => {
    const errors = [];
    page.on('console', (msg) => {
      if (msg.type() === 'error') errors.push(msg.text());
    });
    page.on('pageerror', (err) => errors.push(String(err)));

    await page.route('**/api/auth/options', (r) =>
      r.fulfill({ json: { googleClientId: '', demo: false } }));
    await page.route('**/api/auth/me', (r) =>
      r.fulfill({ json: { id: 7, name: 'Pat Parent', email: 'pat@family.test', role: 'parent' } }));
    await page.route('**/api/parent/children', (r) =>
      r.fulfill({ json: [{ id: 100, nickname: 'Mia', ageBand: '6-7', avatarKey: 'owl', dailyGoalMinutes: 10, hasPin: true, active: true }] }));
    await page.route('**/api/parent/safety-events', (r) =>
      r.fulfill({ json: [{ id: 55, childNickname: 'Mia', category: 'CHILD_DISTRESS', source: 'TUTOR_INPUT', guidance: 'Check in warmly with Mia.' }] }));
    await page.route('**/api/parent/safety-events/55/acknowledge', (r) =>
      r.fulfill({ json: { id: 55, acknowledged: true } }));
    await page.route('**/api/parent/privacy/consent', (r) =>
      r.fulfill({ json: { status: 'GRANTED', policyVersion: '2026-12-25', emailConfirmationRequired: true, grantedAt: '2026-12-25T10:00:00' } }));
    await page.route('**/api/parent/subscription', (r) =>
      r.fulfill({ json: { hasSubscription: false, planCode: 'FAMILY_FREE_PILOT', status: 'PILOT', maxChildren: 4 } }));
    await page.route('**/api/parent/children/100/mastery', (r) =>
      r.fulfill({
        json: {
          childProfileId: 100, nickname: 'Mia', ageBand: '6-7',
          courses: [{
            courseId: 12, courseTitle: 'K-3 Arithmetic Foundations',
            strengths: ['Strong grasp of Counting to 10'],
            focusGaps: ['Practicing next: Two-Digit Subtraction'],
            skills: [{ subtopicId: 1, name: 'Counting to 10', band: '4-5', attempts: 4, masteryPercent: 80, status: 'STRONG' }],
          }],
        },
      }));
    await page.route('**/api/parent/weekly-note', (r) => r.fulfill({ json: { emailEnabled: false, emailAvailable: false, children: [] } }));
    await page.route('**/api/parent/children/100/digest-open', (r) =>
      r.fulfill({ json: { recorded: true, eventType: 'OPENED' } }));
    await page.route('**/api/parent/children/100/session', (r) =>
      r.fulfill({ json: { token: 'child-jwt', child: { childProfileId: 100, nickname: 'Mia', ageBand: '6-7', avatarKey: 'owl', dailyGoalMinutes: 10 } } }));

    await page.route('**/api/slate/me', (r) =>
      r.fulfill({ json: { childProfileId: 100, nickname: 'Mia', ageBand: '6-7', avatarKey: 'owl', dailyGoalMinutes: 10 } }));
    await page.route('**/api/slate/courses', (r) =>
      r.fulfill({
        json: [
          { id: 12, title: 'K-3 Arithmetic Foundations', category: 'K-3 Arithmetic', skillCount: 11, bands: ['4-5', '6-7', '8-9'] },
          { id: 13, title: 'K-3 Reading Foundations', category: 'K-3 Reading', skillCount: 6, bands: ['4-5', '6-7', '8-9'] },
          { id: 14, title: 'K-3 Writing Foundations', category: 'K-3 Writing', skillCount: 5, bands: ['4-5', '6-7', '8-9'] },
        ],
      }));
    await page.route('**/api/slate/rewards?*', (r) =>
      r.fulfill({ json: { streakDays: 2, practiceDays: 3 } }));
    await page.route('**/api/slate/island', (r) =>
      r.fulfill({ json: [{ skill: 'counting-to-10', stage: 'BUILT' }, { skill: 'letter-sounds', stage: 'STARTED' }] }));
    await page.route('**/api/slate/teach', (r) => r.fulfill({ json: {
      spelling: false, tip: 'Trade a ten when there aren’t enough ones.',
      choices: ['Add the ones together.', 'Trade a ten when there aren’t enough ones.', 'Always take the small digit from the big one.'],
      example: { question: 'What is 42 - 17?', pipAnswer: '35', rightAnswer: '25' },
      retry: { question: 'What is 53 - 28?', pipAnswer: '35', rightAnswer: '25' },
    } }));
    await page.route('**/api/slate/sessions', (r) =>
      r.fulfill({ status: 201, json: { sessionId: 500, courseId: 12, targetLength: 4, status: 'IN_PROGRESS' } }));

    let nextCalls = 0;
    await page.route('**/api/slate/sessions/500/next', (r) => {
      nextCalls += 1;
      if (nextCalls === 1) {
        return r.fulfill({ json: { questionId: 1, questionText: '42 - 17 = ?', scaffold: false, countsTowardLength: false, optionsJson: '["25","35"]' } });
      }
      return r.fulfill({ json: { questionId: 2, questionText: 'Build 23 with blocks', scaffold: true, countsTowardLength: true, remediationLevel: 3 } });
    });

    await page.route('**/api/slate/sessions/500/answers', async (r) => {
      const body = JSON.parse(r.request().postData() || '{}');
      if (body.questionId === 1) {
        return r.fulfill({ json: { questionId: 1, evaluationStatus: 'INCORRECT', gentleHint: 'Check the ones column!', followUpProbe: 'Which is bigger: 2 or 7?' } });
      }
      return r.fulfill({ json: { questionId: 2, evaluationStatus: 'CORRECT', attemptEvidence: 'SCAFFOLD', restSuggested: true } });
    });
    await page.route('**/api/slate/sessions/500/probe', (r) =>
      r.fulfill({ json: { questionId: 1, resolved: true, probeCorrect: true, gentleHint: 'Nice catch!' } }));

    await page.addInitScript(() => {
      window.__spoken = [];
      window.speechSynthesis.speak = (utterance) => window.__spoken.push(utterance.text);
      localStorage.setItem('olp_token', 'parent-jwt');
      localStorage.setItem('olp_user', JSON.stringify({ id: 7, name: 'Pat Parent', role: 'parent' }));
    });

    await page.goto(`${BASE_URL}/parent`);
    await expect(page.getByText('Mia')).toBeVisible();

    await page.getByRole('button', { name: 'Safety alerts' }).click();
    await expect(page.getByText('Check in warmly with Mia.')).toBeVisible();
    await page.getByRole('button', { name: 'I’ve seen this' }).click();

    await page.getByRole('button', { name: 'Children' }).click();
    await page.getByRole('button', { name: 'Open Slate' }).click();
    await page.locator('#child-pin-input').fill('1234');
    await page.getByRole('dialog').getByRole('button', { name: 'Open Slate' }).click();

    await expect(page.getByText('Hi, Mia!')).toBeVisible();
    await expect(page.getByText('2 day streak')).toBeVisible();
    await expect(page.getByText('3 stickers')).toBeVisible();

    // The island celebrates what is new once, and explains what built each thing.
    await expect(page.getByText('Something new!')).toBeVisible();
    await page.getByRole('button', { name: /Pip’s island/ }).click();
    await page.getByRole('button', { name: /The stepping stones!/ }).click();
    await expect(page.getByRole('status')).toHaveText('The stepping stones! You built this by learning to count to 10.');
    await page.getByRole('button', { name: 'Back to all activities' }).click();
    await expect(page.getByText('Something new!')).toHaveCount(0);

    // Teach Pip: a wrong fix and a wrong tip are both met kindly.
    await page.getByRole('button', { name: 'Teach Pip' }).click();
    await expect.poll(() => page.evaluate(() => window.__spoken.at(-1))).toContain('What is 42 minus 17? I said 35.');
    await page.getByLabel('The right answer').fill('59');
    await page.getByRole('button', { name: 'Show Pip' }).click();
    await expect(page.getByText('Hmm, not quite. Have one more try!')).toBeVisible();
    await page.getByLabel('The right answer').fill('25');
    await page.getByRole('button', { name: 'Show Pip' }).click();
    await page.getByRole('button', { name: 'Add the ones together.' }).click();
    await expect(page.getByText('I tried that, and it didn’t work.')).toBeVisible();
    await page.getByRole('button', { name: /Trade a ten/ }).click();
    await expect(page.getByText('Now I get it!')).toBeVisible();
    await page.getByRole('button', { name: 'All done' }).click();
    // Reading and writing appear once each, as their own studios.
    await expect(page.locator('.sl-hub-card')).toHaveCount(3);
    await page.locator('.sl-hub-card', { hasText: 'Maths' }).click();
    await expect.poll(() => page.evaluate(() => window.__spoken.at(-1))).toBe('42 minus 17 equals what? Is it 25, or 35?');

    // Easy-win item must NOT advance progress bar.
    await expect(page.locator('.sl-pill-star', { hasText: 'Warm-up star' })).toBeVisible();
    await page.getByRole('button', { name: '35' }).click();
    await page.getByRole('button', { name: 'Check my answer' }).click();
    await expect(page.getByText('Quick detective question!')).toBeVisible();
    await page.getByLabel('Detective answer').fill('7');
    await page.getByRole('button', { name: 'Send my guess' }).click();
    await expect(page.getByText('Nice catch!')).toBeVisible();
    await expect(page.getByRole('progressbar')).toHaveAttribute('aria-valuenow', '0');

    // Level-3 scaffold manipulative submits interactionCompleted -> restSuggested calm break.
    await page.getByRole('button', { name: 'Next question' }).click();
    await expect(page.getByText('Let’s use blocks. Have a play!')).toBeVisible();
    await page.getByRole('button', { name: '+ 1', exact: true }).click();
    await page.getByRole('button', { name: 'I tried it!' }).click();
    await expect(page.getByText('Let’s take a cozy break!')).toBeVisible();

    expect(errors).toEqual([]);
  });

  test('weekly note: parent reads it, turns the email on, and can stop it from the email link', async ({ page }) => {
    let saved = null;
    let stopped = null;
    await page.route('**/api/auth/options', (r) => r.fulfill({ json: { googleClientId: '', demo: false } }));
    await page.route('**/api/auth/me', (r) => r.fulfill({ json: { id: 7, name: 'Pat Parent', email: 'pat@family.test', role: 'parent' } }));
    await page.route('**/api/parent/**', (r) => r.fulfill({ json: [] }));
    await page.route('**/api/parent/children', (r) =>
      r.fulfill({ json: [{ id: 100, nickname: 'Mia', ageBand: '6-7', avatarKey: 'owl', dailyGoalMinutes: 10, hasPin: false, active: true }] }));
    await page.route('**/api/parent/privacy/consent', (r) => r.fulfill({ json: { status: 'GRANTED', policyVersion: '2026-12-25' } }));
    await page.route('**/api/parent/children/100/mastery', (r) => r.fulfill({ json: { courses: [] } }));
    await page.route('**/api/parent/weekly-note', (r) => r.fulfill({ json: { emailEnabled: false, emailAvailable: true,
      children: [{ childId: 100, nickname: 'Mia', lines: ['Mia practised on 3 days this week.', 'Try this at home: Count the stairs.'] }] } }));
    await page.route('**/api/parent/weekly-note/email', (r) => { saved = r.request().postDataJSON(); return r.fulfill({ json: saved }); });
    await page.route('**/api/auth/weekly-note/stop', (r) => { stopped = r.request().postDataJSON(); return r.fulfill({ json: { message: 'ok' } }); });
    await page.addInitScript(() => {
      localStorage.setItem('olp_token', 'parent-jwt');
      localStorage.setItem('olp_user', JSON.stringify({ id: 7, name: 'Pat Parent', role: 'parent' }));
    });

    await page.goto(`${BASE_URL}/parent`);
    await page.getByRole('button', { name: 'Progress' }).click();
    await expect(page.getByText('Mia practised on 3 days this week.')).toBeVisible();
    const email = page.getByRole('checkbox', { name: /Email me this note/ });
    await expect(email).not.toBeChecked();
    await email.click();
    await expect(email).toBeChecked();
    expect(saved).toEqual({ enabled: true });

    await page.goto(`${BASE_URL}/weekly-note/stop?token=abc`);
    expect(stopped).toBeNull();
    await page.getByRole('button', { name: 'Stop weekly notes' }).click();
    await expect(page.getByText('Weekly notes are off')).toBeVisible();
    expect(stopped).toEqual({ token: 'abc' });
  });

  test('reading: stories open for learned sounds, and hints also come in the home language', async ({ page }) => {
    await page.route('**/api/slate/reading/prompts', (r) =>
      r.fulfill({ json: [{ questionId: 9, questionText: 'Read aloud: "cake"', targetWord: 'cake', band: '6-7', skillName: 'Silent-E Words' }] }));
    await page.route('**/api/slate/reading/check', (r) =>
      r.fulfill({ json: { correct: false, misconceptionTag: 'SILENT_E_OMISSION', gentleHint: 'What quiet letter sits at the end?', guardrailBlocked: false } }));
    await page.route('**/api/slate/island', (r) =>
      r.fulfill({ json: [{ skill: 'letter-sounds', stage: 'BUILT' }, { skill: 'cvc-short-vowels', stage: 'BUILT' }, { skill: 'silent-e-words', stage: 'STARTED' }] }));
    await page.addInitScript(() => {
      window.__spoken = [];
      window.speechSynthesis.speak = (u) => window.__spoken.push([u.lang, u.text]);
      window.speechSynthesis.getVoices = () => [];
      sessionStorage.setItem('olp_slate_token', 'child-jwt');
      sessionStorage.setItem('olp_slate_child', JSON.stringify({ id: 100, nickname: 'Mia', ageBand: '6-7', hintLanguage: 'gu' }));
    });

    await page.goto(`${BASE_URL}/slate/reading`);
    await page.getByText('Type it instead').click();
    await page.getByLabel('Or type what you read').fill('cak');
    await page.getByRole('button', { name: 'Check word' }).click();
    await expect(page.getByText('What quiet letter sits at the end?')).toBeVisible();
    await expect(page.locator('.sl-home-hint[lang="gu-IN"]')).toContainText('ચૂપ અક્ષર');
    // No Gujarati voice on this device, so no button that would do nothing.
    await expect(page.locator('.sl-home-hint button')).toHaveCount(0);

    await page.getByRole('button', { name: 'Read a story' }).click();
    await expect(page.locator('.sl-story-card')).toHaveCount(3);
    await page.getByRole('button', { name: 'The Red Hat' }).click();
    await page.getByRole('button', { name: 'Hear mat.' }).click();
    expect(await page.evaluate(() => window.__spoken.at(-1)[1])).toBe('mat');
    for (let i = 0; i < 6; i += 1) await page.getByRole('button', { name: 'Next' }).click();
    await page.getByRole('button', { name: 'a bun' }).click();
    await expect(page.getByText('Hmm, have another look at the story.')).toBeVisible();
    await page.getByRole('button', { name: 'a hat' }).click();
    await expect(page.getByText('Yes! What lovely reading.')).toBeVisible();
  });

  test('sign-in page: Google signs a parent in, and a forgotten password can be replaced', async ({ page }) => {
    let signedIn = null;
    await page.route('https://accounts.google.com/gsi/client', (r) => r.fulfill({
      contentType: 'text/javascript',
      body: `window.google = { accounts: { id: {
        initialize: (o) => { window.__google = o; },
        renderButton: (box) => { const b = document.createElement('button'); b.type = 'button'; b.textContent = 'Google';
          b.onclick = () => window.__google.callback({ credential: 'google-id-token' }); box.append(b); },
      } } };`,
    }));
    await page.route('**/api/auth/options', (r) => r.fulfill({ json: { googleClientId: 'web-client-id', demo: false } }));
    await page.route('**/api/auth/google', (r) => {
      signedIn = JSON.parse(r.request().postData());
      return r.fulfill({ json: { token: 'parent-jwt', user: { id: 7, name: 'Pat Parent', email: 'pat@gmail.com', role: 'parent' } } });
    });
    await page.route('**/api/auth/me', (r) => r.fulfill({ json: { id: 7, name: 'Pat Parent', email: 'pat@gmail.com', role: 'parent' } }));
    await page.route('**/api/parent/**', (r) => r.fulfill({ json: [] }));
    const sent = [];
    await page.route('**/api/auth/password-reset/*', (r) => {
      sent.push([new URL(r.request().url()).pathname.split('/').pop(), JSON.parse(r.request().postData())]);
      return r.fulfill({ json: { message: 'ok' } });
    });

    await page.goto(`${BASE_URL}/signin`);
    await page.getByRole('button', { name: 'Forgot password?' }).click();
    await page.getByLabel('Email you signed up with').fill('pat@gmail.com');
    await page.getByRole('button', { name: 'Send reset code' }).click();
    await page.getByLabel('Reset code').fill('123456');
    await page.getByLabel('New password', { exact: true }).fill('a-new-password');
    await page.getByLabel('Confirm new password').fill('a-new-password');
    await page.getByRole('button', { name: 'Set new password' }).click();
    await expect(page.getByRole('status')).toHaveText('Your password is changed. Please sign in with the new one.');
    await expect(page.locator('#auth-email')).toHaveValue('pat@gmail.com');
    expect(sent.map(([step]) => step)).toEqual(['send-otp', 'reset']);
    expect(sent[1][1]).toMatchObject({ email: 'pat@gmail.com', otpCode: '123456', newPassword: 'a-new-password' });

    await page.getByRole('button', { name: 'Google', exact: true }).click();
    await expect(page).toHaveURL(/\/parent/);
    expect(signedIn).toMatchObject({ idToken: 'google-id-token', role: 'parent' });
  });

  test('writing traces letters beyond b/d/p/q, and prompts follow the server order after each answer', async ({ page }) => {
    await page.addInitScript(() => {
      sessionStorage.setItem('olp_slate_token', 'child-jwt');
      sessionStorage.setItem('olp_slate_child', JSON.stringify({ childProfileId: 100, nickname: 'Mia', ageBand: '6-7' }));
    });
    const words = { 1: 'owl', 2: 'chip', 3: 'zip' };
    let order = [1, 2, 3];
    await page.route('**/api/slate/writing/prompts', (r) =>
      r.fulfill({ json: order.map((id) => ({ questionId: id, targetWord: words[id], band: '6-7' })) }));
    const checks = [];
    await page.route('**/api/slate/writing/check', (r) => {
      checks.push(JSON.parse(r.request().postData()));
      order = [1, 3, 2]; // the answer changed what the child should do next
      return r.fulfill({ json: { correct: true, gentleHint: 'Great tracing!' } });
    });

    await page.goto(`${BASE_URL}/slate/writing`);
    const pad = page.getByLabel('Tracing pad for letter o');
    await pad.scrollIntoViewIfNeeded();
    const box = await pad.boundingBox();
    const at = (i) => [box.x + box.width / 2 + 45 * Math.sin((i * Math.PI) / 12), box.y + box.height / 2 - 45 * Math.cos((i * Math.PI) / 12)];
    await page.mouse.move(...at(0));
    await page.mouse.down();
    for (let i = 1; i <= 24; i += 1) await page.mouse.move(...at(i));
    await page.mouse.up();
    await page.getByRole('button', { name: 'Check my writing' }).click();
    await expect(page.getByText('Great tracing!')).toBeVisible();
    expect(checks[0]).toMatchObject({ questionId: 1, strokeSummary: 'forward', writtenText: '' });

    await page.getByRole('button', { name: 'Next letter' }).click();
    await expect(page.getByLabel('Tracing pad for letter z')).toBeVisible();
  });
});
