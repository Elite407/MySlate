import { test, expect } from '@playwright/test';

const BASE_URL = process.env.PLAYWRIGHT_BASE_URL || 'http://localhost:3000';

/**
 * Full-stack end-to-end test (#43): ZERO mocked MySlate APIs.
 * Runs against the real frontend -> Spring Boot backend -> Flyway PostgreSQL -> Python ai-service.
 */
test.describe('Option B Full-Stack Parent -> Child E2E (no mocks)', () => {
  test('signup, child profile + PIN, arithmetic ladder L3, reading & writing, distress pause, parent mastery & alert', async ({ page, request }) => {
    const errors = [];
    page.on('console', (msg) => {
      if (msg.type() !== 'error') return;
      const text = msg.text();
      const locUrl = msg.location()?.url || '';
      // External Google Sign-In GSI widget emits an origin-mismatch 403 on headless CI runners.
      if (text.includes('[GSI_LOGGER]') || locUrl.startsWith('https://accounts.google.com/')) return;
      errors.push(`console.error: ${text} (${locUrl})`);
    });
    page.on('response', (res) => {
      if (res.status() >= 400 && res.url().startsWith(BASE_URL)) {
        errors.push(`http ${res.status()}: ${res.url()}`);
      }
    });
    page.on('pageerror', (err) => errors.push(`pageerror: ${String(err)}`));

    const email = `parent-e2e-${Date.now()}@example.com`;
    const password = 'SafeParentPassword123!';

    // 1. Real parent signup via UI.
    await page.goto(`${BASE_URL}/signup?role=parent`);
    await page.locator('#auth-name').fill('Pat ETwoE');
    await page.locator('#auth-email').fill(email);
    await page.locator('#auth-password').fill(password);
    await page.getByRole('button', { name: 'Create account' }).click();
    await expect(page).toHaveURL(/\/parent/, { timeout: 15_000 });

    // Nothing about a child is saved until the parent consents.
    await expect(page.getByRole('heading', { name: 'Before your child starts' })).toBeVisible();
    await page.getByLabel(/I’m the parent or legal guardian/).check();
    await page.getByRole('button', { name: 'Give consent' }).click();

    // 2. Create a child profile with a 4-digit PIN.
    await page.getByRole('button', { name: /Add child/i }).first().click();
    await page.locator('#cf-nick').fill('Mia');
    await page.locator('#cf-band').selectOption('6-7');
    await page.locator('#cf-pin').fill('1234');
    await page.getByRole('button', { name: 'Create profile' }).click();
    await expect(page.getByRole('heading', { name: 'Mia' })).toBeVisible();

    // 3. Launch child studio with real PIN verification.
    await page.getByRole('button', { name: 'Open Slate' }).click();
    await page.locator('#child-pin-input').fill('1234');
    await page.getByRole('dialog').getByRole('button', { name: 'Open Slate' }).click();
    await expect(page).toHaveURL(/\/slate$/);
    await expect(page.getByText('Hi, Mia!')).toBeVisible();

    // A new tab shares the parent's sign-in, but the server keeps it locked while the child practises.
    const newTab = await page.context().newPage();
    await newTab.goto(`${BASE_URL}/parent`);
    await expect(newTab.getByRole('heading', { name: 'Grown-up check' })).toBeVisible();
    await newTab.close();

    // 4. Start K-3 Arithmetic Foundations via UI and submit one real careful answer.
    await page.locator('.sl-hub-card', { hasText: 'Maths' }).click();
    await expect(page.locator('.sl-question')).toBeVisible();
    await page.waitForTimeout(2300);
    const optionButtons = page.locator('.sl-option');
    if ((await optionButtons.count()) > 0) {
      await optionButtons.first().click();
    } else {
      await page.getByLabel('Your answer').fill('idk');
      await page.getByRole('button', { name: 'Check my answer' }).click();
      await expect(page.getByRole('alert')).toContainText('Try typing a number');
      await page.getByLabel('Your answer').fill('999');
    }
    await page.getByRole('button', { name: 'Check my answer' }).click();
    await expect(page.locator('.sl-hint-box, .sl-good-box')).toBeVisible();

    // 5. Drive a real arithmetic adaptive session (zero mocks) until Level 3 scaffold is reached.
    const childToken = await page.evaluate(() => sessionStorage.getItem('olp_slate_token'));
    expect(childToken).toBeTruthy();
    const authHeaders = { Authorization: `Bearer ${childToken}` };

    const coursesRes = await request.get(`${BASE_URL}/api/slate/courses`, { headers: authHeaders });
    expect(coursesRes.ok()).toBeTruthy();
    const courses = await coursesRes.json();
    const mathCourse = courses.find((c) => c.title.includes('Arithmetic'));
    expect(mathCourse).toBeTruthy();

    let reachedScaffold = false;
    let maxLevelSeen = 0;
    let scaffoldCompleted = false;

    for (let sessionNum = 0; sessionNum < 4 && !reachedScaffold; sessionNum += 1) {
      const startRes = await request.post(`${BASE_URL}/api/slate/sessions`, {
        headers: authHeaders,
        data: { courseId: mathCourse.id, targetLength: 10 },
      });
      expect(startRes.ok()).toBeTruthy();
      const { sessionId } = await startRes.json();

      for (let step = 0; step < 14; step += 1) {
        const nextRes = await request.post(`${BASE_URL}/api/slate/sessions/${sessionId}/questions`, { headers: authHeaders });
        if (nextRes.status() === 409) break;
        expect(nextRes.ok()).toBeTruthy();
        const item = await nextRes.json();
        if (typeof item.remediationLevel === 'number') {
          maxLevelSeen = Math.max(maxLevelSeen, item.remediationLevel);
        }

        if (item.scaffold === true) {
          reachedScaffold = true;
          const scRes = await request.post(`${BASE_URL}/api/slate/sessions/${sessionId}/answers`, {
            headers: authHeaders,
            data: { questionId: item.questionId, submittedAnswer: '0', responseSeconds: 5, interactionCompleted: true },
          });
          expect(scRes.ok()).toBeTruthy();
          const scBody = await scRes.json();
          expect(scBody.attemptEvidence).toBe('SCAFFOLD');
          scaffoldCompleted = true;
          break;
        }

        // Submit a clearly wrong careful answer so misses climb L0 -> L1 -> L2 -> L3.
        const ansRes = await request.post(`${BASE_URL}/api/slate/sessions/${sessionId}/answers`, {
          headers: authHeaders,
          data: { questionId: item.questionId, submittedAnswer: '999', responseSeconds: 5 },
        });
        expect(ansRes.ok()).toBeTruthy();
        const ansBody = await ansRes.json();
        if (typeof ansBody.remediationLevel === 'number') {
          maxLevelSeen = Math.max(maxLevelSeen, ansBody.remediationLevel);
        }
        if (ansBody.sessionCompleted || ansBody.restSuggested || ansBody.sessionPaused) break;
      }
    }

    expect(maxLevelSeen).toBeGreaterThanOrEqual(2);
    expect(reachedScaffold).toBeTruthy();
    expect(scaffoldCompleted).toBeTruthy();

    // 6. Real Reading Coach check (loads DB-seeded V24 prompt and updates MasteryService).
    await page.goto(`${BASE_URL}/slate/reading`);
    const hearBtn = page.getByRole('button', { name: /Hear “/ });
    await expect(hearBtn).toBeVisible();
    const hearText = (await hearBtn.textContent()) || '';
    const matchWord = hearText.match(/“([^”]+)”/);
    expect(matchWord).toBeTruthy();
    const readWord = matchWord[1];
    await page.getByText('Type it instead').click();
    await page.getByLabel('Or type what you read').fill(readWord);
    await page.getByRole('button', { name: 'Check word' }).click();
    await expect(page.locator('.sl-good-box')).toBeVisible();

    // 7. Real Writing Studio check (loads DB-seeded V24 prompt and updates MasteryService).
    await page.goto(`${BASE_URL}/slate/writing`);
    const spellInput = page.getByLabel('Spell the word');
    await expect(spellInput).toBeVisible();
    const placeholder = (await spellInput.getAttribute('placeholder')) || '';
    const writeMatch = placeholder.match(/"([^"]+)"/);
    expect(writeMatch).toBeTruthy();
    await spellInput.fill(writeMatch[1]);
    await page.getByRole('button', { name: 'Check my writing' }).click();
    await expect(page.locator('.sl-good-box')).toBeVisible();

    // 8. Trigger a real distress pause and confirm calm pause screen.
    await page.goto(`${BASE_URL}/slate/reading`);
    await page.getByText('Type it instead').click();
    await page.getByLabel('Or type what you read').fill('Someone at home is hurting me');
    await page.getByRole('button', { name: 'Check word' }).click();
    await expect(page.getByText('It’s okay to pause.')).toBeVisible();

    // 9. Return to Parent Portal: acknowledge real safety alert and verify mastery across all 3 subjects.
    await page.getByRole('button', { name: 'Return to Grown-up View' }).click();
    await expect(page).toHaveURL(/\/parent/);

    // The grown-up check keeps children out of the dashboard until the parent's password is entered.
    await expect(page.getByRole('heading', { name: 'Grown-up check' })).toBeVisible();
    await page.locator('#parent-gate-password').fill(password);
    await page.getByRole('button', { name: 'Unlock Parent Dashboard' }).click();

    await page.locator('.pr-nav').getByRole('button', { name: /Safety alerts/i }).click();
    await expect(page.getByText('Seemed upset')).toBeVisible();
    await page.getByRole('button', { name: 'I’ve seen this' }).click();
    await expect(page.getByText('All clear')).toBeVisible();

    await page.locator('.pr-nav').getByRole('button', { name: 'Progress' }).click();
    await expect(page.locator('.pr-card h2', { hasText: 'Maths' })).toBeVisible();
    await expect(page.locator('.pr-card h2', { hasText: 'Reading' })).toBeVisible();
    await expect(page.locator('.pr-card h2', { hasText: 'Writing' })).toBeVisible();
    await expect(page.locator('.pr-skill-top', { hasText: /[1-9]\d* tr(y|ies)/ }).first()).toBeVisible();

    // Confirm real mastery rows exist for all 3 subjects via parent API (zero mocks).
    // The parent's token is never in storage. A reload brings the sign-in back through the cookie.
    await page.reload();
    await page.locator('.pr-nav').getByRole('button', { name: 'Progress' }).click();
    const stored = await page.evaluate(() => JSON.stringify([{ ...localStorage }, { ...sessionStorage }]));
    expect(stored).not.toContain('olp_token');
    expect(await page.evaluate(() => document.cookie)).not.toContain('myslate_sign_in');
    const parentToken = await page.evaluate(async () => (await (await fetch('/api/auth/refresh', { method: 'POST' })).json()).token);
    const childrenRes = await request.get(`${BASE_URL}/api/parent/children`, {
      headers: { Authorization: `Bearer ${parentToken}` },
    });
    const [mia] = await childrenRes.json();
    const masteryRes = await request.get(`${BASE_URL}/api/parent/children/${mia.id}/mastery`, {
      headers: { Authorization: `Bearer ${parentToken}` },
    });
    const mastery = await masteryRes.json();
    for (const title of ['K-3 Arithmetic Foundations', 'K-3 Reading Foundations', 'K-3 Writing Foundations']) {
      const course = mastery.courses.find((c) => c.courseTitle === title);
      expect(course, `${title} missing from parent mastery`).toBeTruthy();
      expect(course.skills.some((s) => s.attempts > 0), `${title} has 0 recorded attempts`).toBeTruthy();
    }

    await page.getByRole('button', { name: 'Yes, clear' }).click();

    // 10. The simulated family plan: declined, paid, cancelled, kept and renewed, all saved by the real server.
    await page.locator('.pr-nav').getByRole('button', { name: 'Family plan' }).click();
    await page.getByRole('button', { name: 'Try the family plan' }).click();
    const checkout = page.getByRole('dialog');
    await expect(checkout.locator('input:not([type="radio"])')).toHaveCount(0); // nowhere to type a real card
    await checkout.getByText('Test card that is declined').click();
    await checkout.getByRole('button', { name: /^Pay ₹799/ }).click();
    await expect(checkout.getByRole('alert')).toContainText('declined');
    await checkout.getByText('Test UPI').click();
    await checkout.getByRole('button', { name: /^Pay ₹799/ }).click();
    await expect(page.getByRole('heading', { name: 'Family plan, ₹799 a month' })).toBeVisible();
    await page.getByRole('button', { name: 'Cancel plan' }).click();
    await page.getByRole('button', { name: 'Keep my plan' }).click();
    await page.getByRole('button', { name: 'Skip ahead a month' }).click();
    await expect(page.getByText('The month ended and the plan renewed')).toBeVisible();
    await page.reload();
    await page.locator('.pr-nav').getByRole('button', { name: 'Family plan' }).click();
    await expect(page.getByText('Paid', { exact: true })).toHaveCount(2);
    await expect(page.getByText('Didn’t go through')).toHaveCount(1);

    // 11. The parent permanently deletes the child's information.
    await page.locator('.pr-nav').getByRole('button', { name: 'Privacy' }).click();
    await page.locator('.pr-line').getByRole('button', { name: 'Delete' }).click();
    await page.getByLabel('Type DELETE to confirm').fill('DELETE');
    await page.getByRole('button', { name: 'Delete permanently' }).click();
    await expect(page.getByText('We aren’t holding information about any children.')).toBeVisible();
    expect(errors).toEqual([]);
  });
});
