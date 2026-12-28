import { test, expect } from '@playwright/test';

const PAT = { id: 7, name: 'Pat Parent', email: 'pat@family.test', role: 'parent' };

/** A parent dashboard whose API only accepts `valid.token`. */
async function dashboard(page, valid) {
  await page.route('**/api/auth/options', (r) => r.fulfill({ json: { googleClientId: '', demo: true } }));
  const answers = {
    children: [{ id: 100, nickname: 'Mia', ageBand: '6-7', avatarKey: 'owl', dailyGoalMinutes: 10, hasPin: false, active: true }],
    'privacy/consent': { status: 'GRANTED', policyVersion: '2026-12-25' },
    'children/100/mastery': { courses: [] },
    'weekly-note': { emailEnabled: false, emailAvailable: true, children: [] },
  };
  await page.route('**/api/parent/**', (r) => {
    if (r.request().headers().authorization !== `Bearer ${valid.token}`) return r.fulfill({ status: 401, json: {} });
    return r.fulfill({ json: answers[new URL(r.request().url()).pathname.replace('/api/parent/', '')] ?? [] });
  });
}

test.describe('Parent sign-in (mocked API)', () => {
  test('signing in keeps the token out of storage, and a reload or an expired token renews it once', async ({ page }) => {
    const valid = { token: 'token-1' };
    let renewals = 0;
    let keep = null;
    await dashboard(page, valid);
    await page.route('**/api/auth/login', (r) => {
      keep = r.request().headers()['x-keep-signed-in'];
      return r.fulfill({ json: { token: valid.token, user: PAT, message: 'ok' } });
    });
    await page.route('**/api/auth/refresh', (r) => {
      renewals += 1;
      valid.token = `renewed-${renewals}`;
      return r.fulfill({ json: { token: valid.token, user: PAT } });
    });

    await page.goto('/signin');
    await page.locator('#auth-email').fill(PAT.email);
    await page.locator('#auth-password').fill('SafeParentPassword123!');
    await page.locator('form').getByRole('button', { name: /^Sign in/ }).click();
    await expect(page).toHaveURL(/\/parent/);
    expect(keep).toMatch(/true|false/);
    expect(renewals).toBe(0);
    expect(await page.evaluate(() => JSON.stringify([{ ...localStorage }, { ...sessionStorage }]))).not.toContain('token-1');

    await page.reload();
    await expect(page.locator('.pr-nav')).toBeVisible();
    expect(renewals).toBe(1);

    await page.waitForLoadState('networkidle'); // so that only the click below sends requests
    // The token runs out while the page is open: several requests fail together, and one renewal fixes them all.
    valid.token = 'nothing matches this until it is renewed';
    await page.locator('.pr-nav').getByRole('button', { name: 'Progress' }).click();
    await expect(page.getByRole('checkbox', { name: /Email me this note/ })).toBeVisible();
    expect(renewals).toBe(2);
    await expect(page).toHaveURL(/\/parent/);
  });

  test('a sign-in that has ended, or now belongs to someone else, goes to the sign-in page', async ({ page }) => {
    const valid = { token: 'token-1' };
    let reply = { json: { token: valid.token, user: PAT } };
    await dashboard(page, valid);
    await page.route('**/api/auth/refresh', (r) => r.fulfill(reply));
    await page.goto('/signin');
    await page.evaluate(() => localStorage.setItem('olp_signed_in', '1'));
    await page.goto('/parent');
    await expect(page.locator('.pr-nav')).toBeVisible();

    await page.waitForLoadState('networkidle'); // so that only the click below sends requests
    valid.token = 'someone-else';
    reply = { json: { token: valid.token, user: { ...PAT, id: 99, name: 'Someone Else' } } };
    await page.locator('.pr-nav').getByRole('button', { name: 'Progress' }).click();
    await expect(page).toHaveURL(/\/signin/);

    reply = { status: 401, json: { message: 'Please sign in again' } };
    await page.evaluate(() => localStorage.setItem('olp_signed_in', '1'));
    await page.goto('/parent');
    await expect(page).toHaveURL(/\/signin/);
    expect(await page.evaluate(() => localStorage.getItem('olp_signed_in'))).toBeNull();
  });

  test('a server that cannot be reached does not sign the parent out', async ({ page }) => {
    const valid = { token: 'token-1' };
    let offline = true;
    await dashboard(page, valid);
    await page.route('**/api/auth/refresh', (r) =>
      (offline ? r.abort() : r.fulfill({ json: { token: valid.token, user: PAT } })));
    await page.goto('/signin');
    await page.evaluate(() => localStorage.setItem('olp_signed_in', '1'));
    await page.goto('/parent');
    await expect(page).toHaveURL(/\/signin/);
    offline = false;
    await page.goto('/parent');
    await expect(page.locator('.pr-nav')).toBeVisible();
  });
});

test('a new tab stays shut while a child practises', async ({ page }) => {
  let locked = true;
  await page.route('**/api/auth/options', (r) => r.fulfill({ json: { googleClientId: '', demo: false } }));
  await page.route('**/api/auth/refresh', (r) =>
    r.fulfill({ json: { token: 'parent-jwt', user: { id: 7, name: 'Pat', email: 'pat@family.test', role: 'parent' } } }));
  await page.route('**/api/parent/**', (r) => (locked
    ? r.fulfill({ status: 423, json: { status: 423, message: 'A grown-up needs to unlock the family dashboard' } })
    : r.fulfill({ json: r.request().url().endsWith('/consent') ? { status: 'GRANTED' } : [] })));
  await page.route('**/api/parent/verify-exit', (r) => {
    locked = false;
    return r.fulfill({ json: { verified: true } });
  });
  // Nothing about the child is left in this tab: only the server knows the area is locked.
  await page.addInitScript(() => localStorage.setItem('olp_signed_in', '1'));

  await page.goto('/parent');
  await expect(page.getByRole('heading', { name: 'Grown-up check' })).toBeVisible();
  await page.locator('#parent-gate-password').fill('password-1');
  await page.getByRole('button', { name: 'Unlock Parent Dashboard' }).click();
  await expect(page.getByRole('heading', { name: 'Hi, Pat' })).toBeVisible();
});
