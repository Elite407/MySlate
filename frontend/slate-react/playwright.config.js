import { defineConfig } from '@playwright/test';

const BASE_URL = process.env.PLAYWRIGHT_BASE_URL || 'http://localhost:3000';
const IS_FULLSTACK = process.argv.some((arg) => arg.includes('fullstack'));

export default defineConfig({
  testDir: './tests/e2e',
  timeout: 60_000,
  expect: { timeout: 10_000 },
  retries: process.env.CI ? 1 : 0,
  workers: 1,
  reporter: process.env.CI ? [['list'], ['html', { open: 'never' }]] : 'list',
  use: {
    baseURL: BASE_URL,
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
  },
  projects: [
    {
      name: 'mocked',
      testMatch: /.*\.mocked\.spec\.js$/,
    },
    {
      name: 'fullstack',
      testMatch: /fullstack-.*\.spec\.js$/,
    },
  ],
  webServer: IS_FULLSTACK
    ? undefined
    : {
        command: 'npm run dev -- --port 3000 --strictPort',
        url: BASE_URL,
        reuseExistingServer: !process.env.CI,
        timeout: 60_000,
      },
});
