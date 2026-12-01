import { expect, test } from "@playwright/test";
import {
  createProduct,
  createSeller,
  ensureStock,
  fillCard,
  freshApprovedCard,
  placeOrder,
  SAMPLE_COFFEE,
  SAMPLE_SELLER_ID,
  talaoIsWired,
  vintemIsUp,
} from "./sandbox";

/**
 * A paid order gets one Talão invoice per seller (ADR 0016). Needs Talão running and Balaio started
 * with TALAO_URL (README "Invoices with Talão"), then E2E_TALAO=1; and Vintém, to pay by card.
 */
test.beforeEach(async ({ request }) => {
  test.skip(!talaoIsWired(), "set E2E_TALAO=1 when Talão runs and Balaio's orders service has TALAO_URL");
  test.skip(!(await vintemIsUp(request)), "the Vintém sandbox is not running (start it from the vintem repository)");
});

test("a sample seller's sale gets an authorized invoice whose XML downloads", async ({ page, request }) => {
  await ensureStock(request, SAMPLE_COFFEE, 1);
  const orderId = await placeOrder(page, SAMPLE_COFFEE);
  await fillCard(page, freshApprovedCard());
  await page.getByRole("button", { name: "Pay by card" }).click();
  await expect(page.getByText("Paid by card.")).toBeVisible({ timeout: 20_000 });

  const invoice = page.getByRole("region", { name: "Invoice from Casa Aroma (sample)" });
  // The page refreshes itself while the invoice is being issued.
  await expect(invoice.getByText("Authorized")).toBeVisible({ timeout: 30_000 });
  await expect(invoice.getByText(/^NF-e \d+, series 1$/)).toBeVisible();
  await expect(invoice.getByText(/^(\d{4} ){10}\d{4}$/)).toBeVisible();

  const link = invoice.getByRole("link", { name: "Download XML" });
  expect(await link.getAttribute("href")).toBe(`/orders/${orderId}/invoices/${SAMPLE_SELLER_ID}/xml`);
  const xml = await request.get((await link.getAttribute("href"))!);
  expect(xml.status()).toBe(200);
  expect(xml.headers()["content-type"]).toContain("application/xml");
  const key = /^attachment; filename="nfe-(\d{44})\.xml"$/.exec(xml.headers()["content-disposition"] ?? "")?.[1];
  expect(key, "the file is named after the access key").toBeTruthy();
  await expect(invoice.getByText(key!.replace(/(.{4})(?=.)/g, "$1 "))).toBeVisible();
  expect(await xml.text()).toContain(`Id="NFe${key}"`);
});

test("a seller without a fiscal profile gets no invoice, and the page says why", async ({ page, request }) => {
  const seller = await createSeller(request);
  const product = await createProduct(request, seller, { title: "Leiteira esmaltada", priceMinor: 7990 });
  await placeOrder(page, product);
  await fillCard(page, freshApprovedCard());
  await page.getByRole("button", { name: "Pay by card" }).click();
  await expect(page.getByText("Paid by card.")).toBeVisible({ timeout: 20_000 });

  const invoice = page.getByRole("region", { name: `Invoice from ${seller.name}` });
  await expect(invoice.getByText("This seller does not issue invoices through Balaio yet.")).toBeVisible({ timeout: 30_000 });
  await expect(invoice.getByRole("link", { name: "Download XML" })).toHaveCount(0);
});
