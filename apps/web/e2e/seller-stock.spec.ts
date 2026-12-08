import { expect, test } from "@playwright/test";
import { randomUUID } from "node:crypto";
import { createProduct, createSeller, placeOrder, signInAsSeller } from "./sandbox";

test("a seller receives and writes off stock, and sees the ledger", async ({ page, browser, request }) => {
  const seller = await createSeller(request);
  const title = `Bule ${randomUUID().slice(0, 6)}`;
  const product = await createProduct(request, seller, { title, priceMinor: 6990, stock: 10 });
  await placeOrder(page, product, 2);

  await signInAsSeller(page, seller);
  await page.getByRole("link", { name: "Stock", exact: true }).click();
  await expect(page).toHaveURL(/\/seller\/stock$/);
  const row = page.getByRole("row").filter({ hasText: title });
  // 10 on hand: 8 on sale, 2 held by the unpaid order.
  const cells = row.getByRole("cell");
  await expect(cells.nth(2)).toHaveText("Active");
  await expect(cells.nth(3)).toHaveText("10");
  await expect(cells.nth(4)).toHaveText("2");
  await expect(cells.nth(5)).toHaveText("8");

  await row.getByRole("link", { name: title }).click();
  await expect(page.getByRole("heading", { name: title, level: 1 })).toBeVisible();

  await page.getByLabel("Units").fill("5");
  await page.getByLabel("Reason").fill("Delivery from the pottery");
  await page.getByRole("button", { name: "Save change" }).click();
  await expect(page.getByText("Received 5 units. 13 available now.")).toBeVisible();

  // Reserved units cannot be written off: 13 are available, 15 on hand.
  await page.getByText("Write off").click();
  await page.getByLabel("Units").fill("14");
  await page.getByLabel("Reason").fill("Recount");
  await page.getByRole("button", { name: "Save change" }).click();
  await expect(page.getByText("Only 13 units are available. Units held by unpaid orders cannot be written off.")).toBeVisible();
  await expect(page.getByLabel("Write off")).toBeChecked();
  await expect(page.getByLabel("Units")).toHaveValue("14");

  await page.getByLabel("Units").fill("3");
  await page.getByLabel("Reason").fill("Chipped in transit");
  await page.getByRole("button", { name: "Save change" }).click();
  await expect(page.getByText("Wrote off 3 units. 10 available now.")).toBeVisible();

  const history = page.getByRole("region", { name: "History" });
  const newest = history.getByRole("row").nth(1);
  await expect(newest).toContainText("Written off");
  await expect(newest).toContainText("Chipped in transit · by you");
  await expect(newest).toContainText("−3");
  await expect(history.getByRole("row").filter({ hasText: "Reserved by an order" })).toHaveCount(1);
  await expect(history.getByRole("row").filter({ hasText: "by a Balaio operator" })).toHaveCount(1);

  // Another seller cannot open it.
  const other = await createSeller(request);
  const otherContext = await browser.newContext();
  const otherPage = await otherContext.newPage();
  await signInAsSeller(otherPage, other);
  await otherPage.goto(`/seller/stock/${product}`);
  await expect(otherPage.getByRole("heading", { name: "Page not found" })).toBeVisible();
  await expect(otherPage.getByText(title)).toHaveCount(0);
  await otherContext.close();
});
