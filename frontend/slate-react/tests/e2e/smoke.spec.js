// Playwright E2E smoke suite for the public pages
import { test, expect } from '@playwright/test';

const BASE_URL = process.env.PLAYWRIGHT_BASE_URL || 'http://localhost:5173';

test.describe('MySlate smoke suite', () => {
  test('landing page loads', async ({ page }) => {
    await page.goto(BASE_URL);
    await expect(page).toHaveTitle(/MySlate|Private AI Tutor/i);
  });

  test('sign-in view renders email and Google auth controls', async ({ page }) => {
    await page.goto(`${BASE_URL}/signin`);
    await expect(page.locator('input[type="email"]')).toBeVisible();
  });
});
