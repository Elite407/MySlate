import { test, expect } from '@playwright/test';

const learner = { childProfileId: 100, nickname: 'Mia', ageBand: '6-7', avatarKey: 'owl', dailyGoalMinutes: 10 };

/** The studio with a server that saves the first answer but whose reply never arrives. */
async function studio(page, { nextAfter, complete, savedReply }) {
  let answers = 0;
  const fixed = {
    me: learner,
    courses: [{ id: 12, title: 'K-3 Arithmetic Foundations', category: 'K-3 Arithmetic', skillCount: 11, bands: ['6-7'] }],
    rewards: { streakDays: 0, practiceDays: 0 },
    island: [],
    teach: {},
    sessions: { sessionId: 500, courseId: 12, targetLength: 6, status: 'IN_PROGRESS' },
    'sessions/500/complete': complete,
  };
  await page.route('**/api/slate/**', (r) => {
    const path = new URL(r.request().url()).pathname.replace('/api/slate/', '');
    if (path === 'sessions/500/answers') {
      answers += 1;
      if (answers === 1) return r.abort('connectionreset');
      return savedReply ? r.fulfill({ json: savedReply }) : r.fulfill({ status: 409, json: { status: 409, message: 'That question has already been answered' } });
    }
    if (path === 'sessions/500/questions') {
      if (answers === 0) return r.fulfill({ json: { questionId: 1, questionText: '7 + 8 = ?', countsTowardLength: true } });
      return nextAfter ? r.fulfill({ json: nextAfter }) : r.fulfill({ status: 409, json: { status: 409 } });
    }
    return r.fulfill({ json: fixed[path] });
  });
  await page.addInitScript((child) => {
    sessionStorage.setItem('olp_slate_token', 'child-jwt');
    sessionStorage.setItem('olp_slate_child', JSON.stringify(child));
  }, learner);
  await page.goto('/slate');
  await page.locator('.sl-hub-card', { hasText: 'Maths' }).click();
  await page.getByLabel('Your answer').fill('15');
  await page.getByRole('button', { name: 'Check my answer' }).click();
  await expect(page.getByRole('alert')).toContainText('tapping once more');
  await page.getByRole('button', { name: 'Check my answer' }).click();
}

test('a saved answer whose reply was lost moves on to the next question', async ({ page }) => {
  await studio(page, { nextAfter: { questionId: 2, questionText: '3 + 4 = ?', countsTowardLength: true } });
  await expect(page.locator('.sl-question')).toContainText('3 + 4');
  await expect(page.getByRole('alert')).toHaveCount(0);
  await expect(page.getByText('1 of 6 done')).toBeVisible();
});

test('the second tap shows the saved reply, so the child learns how it went', async ({ page }) => {
  await studio(page, { savedReply: { questionId: 1, evaluationStatus: 'INCORRECT', attemptEvidence: 'CAREFUL', gentleHint: 'Count the ones once more.' } });
  await expect(page.getByText('Count the ones once more.')).toBeVisible();
  await expect(page.getByRole('alert')).toHaveCount(0);
  await expect(page.getByText('1 of 6 done')).toBeVisible();
});

test('if the lost reply was a pause, the calm screen still appears', async ({ page }) => {
  await studio(page, { complete: { sessionId: 500, status: 'PAUSED' } });
  await expect(page.getByText('It’s okay to pause.')).toBeVisible();
});
