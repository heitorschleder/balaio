import { expect, request as playwrightRequest, test } from "@playwright/test";
import { statSync } from "node:fs";
import { createProduct, createSeller, type Seller } from "../e2e/sandbox";
import { hold, saveGif } from "./record";

const typing = { delay: 40 };

let seller: Seller;

// Seeded before the page exists, so the recording does not open on a blank screen while it runs.
test.beforeAll(async () => {
  const request = await playwrightRequest.newContext();
  // A fresh sample seller per run, so the product list shows exactly these products.
  seller = await createSeller(request, "Ateliê Barro Vivo (sample)");
  await createProduct(request, seller, { title: "Caneca de cerâmica 300 ml", priceMinor: 5900, sku: "ABV-001" });
  await createProduct(request, seller, { title: "Prato raso de cerâmica 27 cm", priceMinor: 8400, sku: "ABV-002" });
  await request.dispose();
});

test("records a seller listing a product", async ({ page }) => {
  await page.goto("/seller/login");
  await hold(page, 1000);
  await page.getByLabel("API key").pressSequentially(seller.apiKey, { delay: 15 });
  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(page).toHaveURL(/\/seller\/products$/);
  await expect(page.getByRole("row").filter({ hasText: "Caneca de cerâmica 300 ml" })).toContainText("R$ 59,00");
  // This GIF is public: no test-run SKUs on screen.
  await expect(page.getByRole("table")).not.toContainText("E2E-");
  await hold(page, 2500);

  await page.getByRole("link", { name: "New product" }).click();
  await page.getByLabel("SKU").pressSequentially("ABV-003", typing);
  await page.getByLabel("Title").pressSequentially("Travessa de cerâmica oval", typing);
  await page.getByLabel("Category").selectOption("cozinha");
  await page.getByLabel("Price (R$)").pressSequentially("129,00", typing);
  await page.getByRole("button", { name: "Create product" }).click();
  await expect(page.getByText("It is a draft: set the status to Active")).toBeVisible();
  await hold(page, 2000);

  await page.getByLabel("Status").selectOption("ACTIVE");
  await page.getByRole("button", { name: "Save changes" }).click();
  await expect(page.getByText("Saved.")).toBeVisible();
  await hold(page);

  await page.getByRole("link", { name: "Products", exact: true }).click();
  const row = page.getByRole("row").filter({ hasText: "Travessa de cerâmica oval" });
  await expect(row).toContainText("R$ 129,00");
  await expect(row).toContainText("Active");
  await hold(page, 2000);

  await row.getByRole("link").first().click();
  await page.getByRole("link", { name: "View in the store" }).click();
  await expect(page.getByRole("heading", { level: 1 })).toHaveText("Travessa de cerâmica oval");
  await expect(page.getByRole("link", { name: seller.name })).toBeVisible();
  await hold(page, 3000);

  const gif = await saveGif(page, "demo-seller", 960);
  expect(statSync(gif).size).toBeLessThan(4 * 1024 * 1024);
});
