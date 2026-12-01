import { expect, test } from "@playwright/test";
import { randomUUID } from "node:crypto";
import { statSync } from "node:fs";
import {
  CATALOG_URL,
  claimPackageOf,
  courierStep,
  createCourier,
  freshApprovedCard,
  ORDERS_URL,
  SAMPLE_CPF,
  sendPosition,
  vintemIsUp,
} from "../e2e/sandbox";
import { hold, saveGif } from "./record";

const typing = { delay: 40 };
/** "Café em grãos descafeinado 250 g" from Casa Aroma, in the sample catalog every stack loads. */
const SAMPLE_COFFEE = "00000000-0000-4000-b200-000000000003";
const ADMIN = { Authorization: `Bearer ${process.env.BALAIO_ADMIN_TOKEN ?? "sandbox-admin-token"}` };

test("records a shopper buying by card and following the package", async ({ page, request }) => {
  test.skip(!(await vintemIsUp(request)), "the Vintém sandbox is not running (start it from the vintem repository)");

  // Each recording sells 2 units of a sample product; receive more first if earlier runs used them up.
  const stock = await (await request.get(`${ORDERS_URL}/admin/stock/${SAMPLE_COFFEE}`, { headers: ADMIN })).json();
  if (stock.available < 2) {
    const received = await request.post(`${ORDERS_URL}/admin/stock/${SAMPLE_COFFEE}/adjustments`, {
      headers: { ...ADMIN, "Idempotency-Key": `demo-restock-${randomUUID()}` },
      data: { delta: 20, reason: "demo recording restock" },
    });
    expect(received.ok(), `restock → ${received.status()}`).toBeTruthy();
  }

  // The sample seller's store: e2e runs add products of their own sellers, never to a sample seller,
  // so these screens show sample data only. Counts come from the API, not from memory.
  const count = async (query: string) =>
    (await (await request.get(`${CATALOG_URL}/search?seller=casa-aroma&${query}`)).json()).total as number;
  const [all, coffee] = [await count("size=1"), await count("category=cafe&size=1")];

  await page.goto("/sellers/casa-aroma");
  await expect(page.getByRole("heading", { level: 1 })).toHaveText("Casa Aroma (sample)");
  await expect(page.getByRole("heading", { level: 2, name: /products?$/ })).toContainText(`${all} products`);
  await hold(page);

  await page.getByRole("link", { name: /^Cafés e chás/ }).first().click();
  await expect(page.getByRole("heading", { level: 2, name: /products?$/ })).toContainText(`${coffee} products`);
  await hold(page);

  await page.getByRole("link", { name: "Café em grãos descafeinado 250 g" }).click();
  await expect(page).toHaveURL(new RegExp(`/products/${SAMPLE_COFFEE}$`));
  await expect(page.getByText("R$ 38,90")).toBeVisible();
  await hold(page);
  await page.getByLabel("Quantity").selectOption("2");
  await page.getByRole("button", { name: "Add to cart" }).click();
  await expect(page.getByText("Added to your cart.")).toBeVisible();

  await page.getByRole("link", { name: /^Cart/ }).click();
  await expect(page.getByText("R$ 77,80").first()).toBeVisible();
  await hold(page);
  await page.getByLabel("Full name").pressSequentially("Ana Lima", typing);
  await page.getByLabel("Email").pressSequentially("ana@example.com", typing);
  await page.getByLabel("CPF").pressSequentially(SAMPLE_CPF, typing);
  await page.getByLabel("CEP").pressSequentially("80010-000", typing);
  await page.getByLabel("State").selectOption("PR");
  await page.getByLabel("City").pressSequentially("Curitiba", typing);
  await page.getByLabel("District").pressSequentially("Centro", typing);
  await page.getByLabel("Street").pressSequentially("Rua XV de Novembro", typing);
  await page.getByLabel("Number").pressSequentially("123", typing);
  await page.getByRole("button", { name: "Place order" }).click();
  await expect(page).toHaveURL(/\/orders\/[0-9a-f-]{36}$/);
  await expect(page.getByText("Awaiting payment")).toBeVisible();
  await hold(page);

  await page.getByLabel("Card number").pressSequentially(freshApprovedCard(), typing);
  await page.getByLabel("Expiry (MM/YY)").pressSequentially("12/30", typing);
  await page.getByLabel("Security code").pressSequentially("123", typing);
  await page.getByLabel("Name on card").pressSequentially("Ana Lima", typing);
  await page.getByRole("button", { name: "Pay by card" }).click();
  await expect(page.getByText("Confirmed", { exact: true })).toBeVisible({ timeout: 20_000 });
  await expect(page.getByText("Paid by card.")).toBeVisible();
  const orderId = page.url().split("/").pop()!;

  // The package appears once shipping has the order; then a courier moves it while the page watches.
  const card = page.getByRole("region", { name: /^Package from Casa Aroma/ });
  await expect(card.getByText("Live: changes appear here as they happen.")).toBeVisible({ timeout: 20_000 });
  await card.scrollIntoViewIfNeeded();
  await hold(page, 2000);
  const courier = await createCourier(request);
  const shipment = await claimPackageOf(request, courier, orderId);
  await expect(card.getByText("Courier assigned").first()).toBeVisible();
  await hold(page);
  await courierStep(request, courier, shipment, "pickup");
  await expect(card.getByText("On its way").first()).toBeVisible();
  await sendPosition(request, courier, shipment, { lat: -25.4297, lng: -49.2711, accuracyM: 8 });
  await expect(card.getByText("-25.42970, -49.27110")).toBeVisible();
  await hold(page, 2000);
  await courierStep(request, courier, shipment, "deliver");
  await expect(card.getByText("Delivered").first()).toBeVisible();
  await hold(page, 3000);

  const gif = await saveGif(page, "demo-storefront", 960, 8);
  expect(statSync(gif).size).toBeLessThan(4 * 1024 * 1024);
});
