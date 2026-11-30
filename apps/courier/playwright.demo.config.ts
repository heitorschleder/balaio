import { defineConfig } from '@playwright/test';

import { WEB_URL, webServer } from './e2e/web-server';

/**
 * Records the README demo of the courier app: `npm run export:web && npm run demo` writes
 * docs/images/demo-courier.gif. Needs the Balaio stack and the Vintém sandbox running (the package
 * comes from a real paid order), and ffmpeg. Not part of `npm run e2e`.
 */
const size = { width: 390, height: 844 };

export default defineConfig({
  testDir: './demo',
  testMatch: '*.demo.ts',
  timeout: 180_000,
  workers: 1,
  reporter: [['list']],
  use: {
    baseURL: WEB_URL,
    browserName: 'chromium',
    viewport: size,
    video: { mode: 'on', size },
    launchOptions: { slowMo: 250 },
  },
  webServer,
});
