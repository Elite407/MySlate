import { test, expect } from '@playwright/test';

test('practice still works while the server is one version behind the site', async ({ page }) => {
  const learner = { childProfileId: 100, nickname: 'Mia', ageBand: '6-7', avatarKey: 'owl', dailyGoalMinutes: 10 };
  const answers = {
    me: learner,
    courses: [{ id: 12, title: 'K-3 Arithmetic Foundations', category: 'K-3 Arithmetic', skillCount: 11, bands: ['6-7'] }],
    rewards: { streakDays: 0, practiceDays: 0 },
    island: [],
    teach: {},
    sessions: { sessionId: 500, courseId: 12, targetLength: 6, status: 'IN_PROGRESS' },
    'sessions/500/next': { questionId: 1, questionText: '7 + 8 = ?', countsTowardLength: true },
    // The old server marked words as a wrong answer, so the question is closed and practice must move on.
    'sessions/500/answers': { questionId: 1, evaluationStatus: 'INVALID_SUBMISSION', attemptEvidence: 'CAREFUL', gentleHint: 'Count on from 8.' },
  };
  await page.route('**/api/slate/**', (r) => {
    const json = answers[new URL(r.request().url()).pathname.replace('/api/slate/', '')];
    return json ? r.fulfill({ json }) : r.fulfill({ status: 500, json: { status: 500 } });
  });
  await page.addInitScript((child) => {
    sessionStorage.setItem('olp_slate_token', 'child-jwt');
    sessionStorage.setItem('olp_slate_child', JSON.stringify(child));
  }, learner);

  await page.goto('/slate');
  await page.locator('.sl-hub-card', { hasText: 'Maths' }).click();
  await page.getByLabel('Your answer').fill('idk');
  await page.getByRole('button', { name: 'Check my answer' }).click();
  await expect(page.getByText('Count on from 8.')).toBeVisible();
  await expect(page.getByRole('button', { name: 'Check my answer' })).toHaveCount(0);
});
