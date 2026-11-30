import { defineConfig, devices } from '@playwright/test';

import { WEB_URL, webServer } from './e2e/web-server';

/**
 * Runs the web build of the app (npm run export:web) against a running stack (docker compose up).
 * The shipping service must allow the origin http://localhost:8424, which compose does by default.
 */
export default defineConfig({
  testDir: './e2e',
  timeout: 60_000,
  fullyParallel: false,
  workers: 1,
  use: { baseURL: WEB_URL, trace: 'retain-on-failure' },
  webServer,
  projects: [
    { name: 'phone', use: { ...devices['Desktop Chrome'], viewport: { width: 390, height: 844 } } },
    {
      name: 'desktop',
      use: { ...devices['Desktop Chrome'], viewport: { width: 1440, height: 900 } },
      testMatch: /screenshots\.spec\.ts/,
    },
  ],
});
