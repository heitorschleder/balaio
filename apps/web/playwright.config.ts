import { defineConfig, devices } from "@playwright/test";

/**
 * End-to-end tests against a running stack: `docker compose up --build` from the repo root, plus
 * the Vintém sandbox for the payment tests (they skip with a reason when it is down).
 * WEB_URL, CATALOG_URL, ORDERS_URL and VINTEM_URL override the default ports.
 */
export default defineConfig({
  testDir: "e2e",
  fullyParallel: true,
  reporter: [["list"]],
  timeout: 60_000,
  use: {
    baseURL: process.env.WEB_URL ?? "http://localhost:8423",
    trace: "retain-on-failure",
  },
  projects: [{ name: "chromium", use: { ...devices["Desktop Chrome"] } }],
});
