import { defineConfig, devices } from '@playwright/test';

/**
 * Runs the web build of the app (npm run export:web) against a running stack (docker compose up).
 * The shipping service must allow the origin http://localhost:8424, which compose does by default.
 */
export default defineConfig({
  testDir: './e2e',
  timeout: 60_000,
  fullyParallel: false,
  workers: 1,
  use: { baseURL: 'http://localhost:8424', trace: 'retain-on-failure' },
  webServer: {
    command: 'npx serve --single --no-clipboard --listen 8424 dist',
    url: 'http://localhost:8424',
    reuseExistingServer: !process.env.CI,
  },
  projects: [
    { name: 'phone', use: { ...devices['Desktop Chrome'], viewport: { width: 390, height: 844 } } },
    {
      name: 'desktop',
      use: { ...devices['Desktop Chrome'], viewport: { width: 1440, height: 900 } },
      testMatch: /screenshots\.spec\.ts/,
    },
  ],
});
