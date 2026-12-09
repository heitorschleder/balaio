import { expect, test, type Page } from "@playwright/test";
import { randomUUID } from "node:crypto";

/**
 * The storefront embeds Prosa's widget when the web container has PROSA_WIDGET_URL (ADR 0014). Set the
 * same value here as in the stack: `PROSA_WIDGET_URL=… docker compose up -d web` then
 * `PROSA_WIDGET_URL=… npm run e2e`. The script is served by a stand-in, so Prosa need not run.
 */
const WIDGET_URL = process.env.PROSA_WIDGET_URL?.trim() || null;
const SAMPLE_PRODUCT = "/products/00000000-0000-4000-b200-000000000002";

/** A stand-in for Prosa's loader: one launcher button, as the real one draws. Counts its loads. */
async function standInWidget(page: Page): Promise<{ loads: () => number }> {
  let loads = 0;
  await page.route(WIDGET_URL!, async (route) => {
    loads += 1;
    await route.fulfill({
      contentType: "text/javascript",
      body: `(() => {
        const b = document.createElement("button");
        b.type = "button";
        b.dataset.prosaLauncher = "";
        b.setAttribute("aria-label", "Chat with support");
        b.textContent = "Help";
        document.body.append(b);
      })();`,
    });
  });
  return { loads: () => loads };
}

/** Signs a new buyer up through the storefront (ADR 0019). */
async function signUpBuyer(page: Page): Promise<void> {
  await page.goto("/account/sign-up");
  await page.getByLabel("Full name").fill("Davi Prado");
  await page.getByLabel("Email").fill(`buyer-${randomUUID().slice(0, 8)}@example.com`);
  await page.getByLabel("Password").fill("correct horse battery");
  await page.getByRole("button", { name: "Create account" }).click();
  await expect(page).toHaveURL(/\/account\/orders$/);
}

const BUYER_PASS = 'meta[name="prosa-buyer-pass"]';

test.describe("without PROSA_WIDGET_URL", () => {
  test.skip(WIDGET_URL !== null, "the stack under test has PROSA_WIDGET_URL set");

  test("the storefront has no widget tag", async ({ page }) => {
    await page.goto("/");
    await expect(page.getByRole("link", { name: "Balaio" })).toBeVisible();
    await expect(page.locator('script[src*="widget"]')).toHaveCount(0);
    await expect(page.locator("[data-prosa-launcher]")).toHaveCount(0);
  });

  test("a signed-in buyer's support pass is not written into the page", async ({ page }) => {
    await signUpBuyer(page);
    await page.goto("/");
    await expect(page.locator(BUYER_PASS)).toHaveCount(0);
  });
});

test.describe("with PROSA_WIDGET_URL", () => {
  test.skip(WIDGET_URL === null, "set PROSA_WIDGET_URL here and in the web container");

  test("the shop loads the widget once across pages, and the seller dashboard has none", async ({ page }) => {
    const widget = await standInWidget(page);
    await page.goto("/");
    await expect(page.getByRole("button", { name: "Chat with support" })).toBeVisible();

    await page.getByRole("link", { name: "Café moído para coado 250 g" }).first().click();
    await expect(page.getByRole("heading", { level: 1 })).toHaveText("Café moído para coado 250 g");
    await expect(page.getByRole("button", { name: "Chat with support" })).toHaveCount(1);
    expect(widget.loads()).toBe(1);

    await page.getByRole("link", { name: "Seller dashboard" }).click();
    await expect(page).toHaveURL(/\/seller/);
    await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
    await expect(page.locator("[data-prosa-launcher]")).toHaveCount(0);
  });

  test("going back from the shop to the seller pages leaves no launcher behind", async ({ page }) => {
    await standInWidget(page);
    await page.goto("/seller/login");
    await page.getByRole("link", { name: "Back to the storefront" }).click();
    await expect(page.getByRole("button", { name: "Chat with support" })).toBeVisible();
    await page.goBack();
    await expect(page).toHaveURL(/\/seller\/login/);
    await expect(page.getByRole("link", { name: "Back to the storefront" })).toBeVisible();
    await expect(page.locator("[data-prosa-launcher]")).toHaveCount(0);
  });

  test("the shop works when Prosa does not answer", async ({ page }) => {
    const errors: Error[] = [];
    page.on("pageerror", (error) => errors.push(error));
    await page.route(WIDGET_URL!, (route) => route.abort("connectionrefused"));
    await page.goto(SAMPLE_PRODUCT);
    await expect(page.getByRole("heading", { level: 1 })).toHaveText("Café moído para coado 250 g");
    await expect(page.getByRole("button", { name: "Add to cart" })).toBeVisible();
    await expect(page.locator("[data-prosa-launcher]")).toHaveCount(0);
    expect(errors).toEqual([]);
  });

  test("a signed-in buyer's support pass is in the page for the widget, and gone after signing out", async ({ page }) => {
    await standInWidget(page);
    await page.goto("/");
    await expect(page.locator(BUYER_PASS)).toHaveCount(0);

    await signUpBuyer(page);
    await page.goto("/");
    await expect(page.locator(BUYER_PASS)).toHaveAttribute("content", /^sp_[A-Za-z0-9_-]{43}$/);

    await page.goto("/account/orders");
    await page.getByRole("button", { name: "Sign out" }).click();
    await expect(page).toHaveURL(/reason=signed-out/);
    await expect(page.locator(BUYER_PASS)).toHaveCount(0);
  });
});
