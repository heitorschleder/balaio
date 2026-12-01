import { expect, test } from "@playwright/test";
import { randomUUID } from "node:crypto";
import {
  createProduct,
  createSeller,
  fillCard,
  freshApprovedCard,
  placeOrder,
  signInAsSeller,
  vintemIsUp,
} from "./sandbox";

test("a seller sees an order for their product, and only their part of it", async ({ page, browser, request }) => {
  const seller = await createSeller(request);
  const other = await createSeller(request);
  const title = `Leiteira ${randomUUID().slice(0, 6)}`;
  const product = await createProduct(request, seller, { title, priceMinor: 4590 });
  const orderId = await placeOrder(page, product, 2);

  await signInAsSeller(page, seller);
  await page.getByRole("link", { name: "Orders", exact: true }).click();
  await expect(page).toHaveURL(/\/seller\/orders$/);
  await expect(page.getByRole("link", { name: "Orders", exact: true })).toHaveAttribute("aria-current", "page");

  const row = page.getByRole("row").filter({ hasText: orderId.slice(0, 8) });
  await expect(row).toContainText(`2 × ${title}`);
  await expect(row).toContainText("R$ 91,80");
  await expect(row).toContainText("Awaiting payment");
  await expect(row).toContainText("Ana Lima");
  await expect(row).toContainText("Not paid yet");

  // On a phone, items, total and shipment move into the Order and Status cells, labelled for screen readers.
  await page.setViewportSize({ width: 390, height: 900 });
  const cells = row.getByRole("cell");
  await expect(cells.first()).toContainText(`Items: 2 × ${title}`);
  await expect(cells.first()).toContainText("Your total: R$ 91,80");
  await expect(row.getByText("Shipment: Not paid yet")).toBeVisible();
  await page.setViewportSize({ width: 1280, height: 720 });

  await page.getByRole("link", { name: "Cancelled" }).click();
  await expect(page.getByText("No cancelled orders")).toBeVisible();

  // Another seller's dashboard does not list it.
  const otherContext = await browser.newContext();
  const otherPage = await otherContext.newPage();
  await signInAsSeller(otherPage, other);
  await otherPage.goto("/seller/orders");
  await expect(otherPage.getByText("No orders yet")).toBeVisible();
  await otherContext.close();
});

test.describe("paid orders", () => {
  test.beforeEach(async ({ request }) => {
    test.skip(!(await vintemIsUp(request)), "the Vintém sandbox is not running (start it from the vintem repository)");
  });

  test("a paid order shows its package's state", async ({ page, request }) => {
    const seller = await createSeller(request);
    const product = await createProduct(request, seller, { title: `Chaleira ${randomUUID().slice(0, 6)}`, priceMinor: 15990 });
    const orderId = await placeOrder(page, product);
    await fillCard(page, freshApprovedCard());
    await page.getByRole("button", { name: "Pay by card" }).click();
    await expect(page.getByText("Paid by card.")).toBeVisible({ timeout: 20_000 });

    await signInAsSeller(page, seller);
    // Shipping creates the package from order.confirmed, a moment after the payment.
    await expect(async () => {
      await page.goto("/seller/orders");
      const row = page.getByRole("row").filter({ hasText: orderId.slice(0, 8) });
      await expect(row).toContainText("Confirmed", { timeout: 1_000 });
      await expect(row).toContainText("Ready for pickup", { timeout: 1_000 });
    }).toPass({ timeout: 20_000 });
  });
});
