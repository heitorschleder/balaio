import { defineConfig } from "@playwright/test";

/**
 * Records the README demos against running stacks (`docker compose up --build` here, and the Vintém
 * sandbox for payment): `npm run demo` writes docs/images/demo-storefront.gif and demo-seller.gif.
 * Needs ffmpeg. Not part of `npm run e2e`.
 */
const size = { width: 1280, height: 720 };

export default defineConfig({
  testDir: "demo",
  testMatch: "*.demo.ts",
  workers: 1,
  reporter: [["list"]],
  timeout: 180_000,
  use: {
    baseURL: process.env.WEB_URL ?? "http://localhost:8423",
    browserName: "chromium",
    viewport: size,
    video: { mode: "on", size },
    launchOptions: { slowMo: 250 },
  },
});
