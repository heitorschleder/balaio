import { expect, test } from "@playwright/test";
import { randomUUID } from "node:crypto";
import { createSeller, signInAsSeller } from "./sandbox";

test("the dashboard needs a valid key", async ({ page }) => {
  await page.goto("/seller/products");
  await expect(page).toHaveURL(/\/seller\/login$/);

  await page.getByLabel("API key").fill("vk_test_NotASellerKey");
  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(page.getByText(/start with bk_test_/)).toBeVisible();

  await page.getByLabel("API key").fill(`bk_test_${"X".repeat(32)}`);
  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(page.getByText("This API key is not valid.")).toBeVisible();
});

test("a seller creates a draft, puts it on sale and signs out", async ({ page, request }) => {
  const seller = await createSeller(request);
  await signInAsSeller(page, seller);
  await expect(page.getByText("You have no products yet")).toBeVisible();
  await expect(page.getByText(seller.name)).toBeVisible();
  await expect(page.getByRole("link", { name: "Store page" })).toHaveAttribute("href", `/sellers/${seller.slug}`);
  await expect(page.getByRole("link", { name: "Products", exact: true })).toHaveAttribute("aria-current", "page");
  await expect(page.locator(".tr-stat").filter({ hasText: "Drafts" })).toContainText("0");

  await page.getByRole("link", { name: "New product" }).click();
  await page.getByLabel("SKU").fill("LT-001");
  await page.getByLabel("Title").fill("Leiteira de inox 1 L");
  await page.getByLabel("Category").selectOption("cozinha");
  await page.getByLabel("Price (R$)").fill("74,9O");
  await page.getByRole("button", { name: "Create product" }).click();
  await expect(page.getByText("Enter an amount such as 20,00 or 1.234,56.")).toBeVisible();
  await expect(page.getByLabel("Category")).toHaveValue("cozinha");

  await page.getByLabel("Price (R$)").fill("74,90");
  await page.getByRole("button", { name: "Create product" }).click();
  await expect(page.getByText("It is a draft: set the status to Active")).toBeVisible();

  await page.getByLabel("Status").selectOption("ACTIVE");
  await page.getByRole("button", { name: "Save changes" }).click();
  await expect(page.getByText("Saved.")).toBeVisible();
  await expect(page.getByRole("link", { name: "View in the store" })).toBeVisible();

  await page.getByRole("link", { name: "Products", exact: true }).click();
  await expect(page.locator(".tr-stat").filter({ hasText: "Active" })).toContainText("1");
  const row = page.getByRole("row").filter({ hasText: "Leiteira de inox 1 L" });
  await expect(row).toContainText("R$ 74,90");
  await expect(row).toContainText("Active");

  await page.getByRole("button", { name: "Sign out" }).click();
  await expect(page.getByText("You are signed out.")).toBeVisible();
  await page.goto("/seller/products");
  await expect(page).toHaveURL(/\/seller\/login$/);
});

test("a duplicate SKU is reported on the SKU field", async ({ page, request }) => {
  const seller = await createSeller(request);
  await signInAsSeller(page, seller);
  for (const attempt of [1, 2]) {
    await page.goto("/seller/products/new");
    await page.getByLabel("SKU").fill("DUP-1");
    await page.getByLabel("Title").fill(`Produto ${attempt}`);
    await page.getByLabel("Category").selectOption("cozinha");
    await page.getByLabel("Price (R$)").fill("10,00");
    await page.getByRole("button", { name: "Create product" }).click();
  }
  await expect(page.getByText("You already have a product with this SKU.")).toBeVisible();
});

test("saving over someone else's newer edit is refused, not overwritten", async ({ page, context, request }) => {
  const seller = await createSeller(request);
  await signInAsSeller(page, seller);
  await page.goto("/seller/products/new");
  await page.getByLabel("SKU").fill(`C-${randomUUID().slice(0, 6)}`);
  await page.getByLabel("Title").fill("Bule de ágata 1 L");
  await page.getByLabel("Category").selectOption("cozinha");
  await page.getByLabel("Price (R$)").fill("69,90");
  await page.getByRole("button", { name: "Create product" }).click();
  await expect(page).toHaveURL(/created=1/);

  const other = await context.newPage();
  await other.goto(page.url());
  await other.getByLabel("Price (R$)").fill("79,90");
  await other.getByRole("button", { name: "Save changes" }).click();
  await expect(other.getByText("Saved.")).toBeVisible();

  await page.getByLabel("Title").fill("Bule de ágata 1,5 L");
  await page.getByRole("button", { name: "Save changes" }).click();
  await expect(page.getByText(/changed since you opened it/)).toBeVisible();

  await page.getByRole("link", { name: "Reload the product" }).click();
  await expect(page.getByLabel("Price (R$)")).toHaveValue("79,90");
  await expect(page.getByLabel("Title")).toHaveValue("Bule de ágata 1 L");
});
