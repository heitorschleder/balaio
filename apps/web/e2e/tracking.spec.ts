import { expect, test, type APIRequestContext, type Page } from "@playwright/test";
import { randomUUID } from "node:crypto";
import {
  claimPackageOf,
  courierStep,
  createCourier,
  createProduct,
  createSeller,
  fillCard,
  freshApprovedCard,
  placeOrder,
  sendPosition,
  vintemIsUp,
} from "./sandbox";

/** Places and pays an order for a new seller's product. */
async function payNewOrder(page: Page, request: APIRequestContext): Promise<{ orderId: string; sellerName: string }> {
  const seller = await createSeller(request);
  const product = await createProduct(request, seller, { title: `Chaleira ${randomUUID().slice(0, 6)}`, priceMinor: 15990 });
  const orderId = await placeOrder(page, product);
  await fillCard(page, freshApprovedCard());
  await page.getByRole("button", { name: "Pay by card" }).click();
  await expect(page.getByText("Paid by card.")).toBeVisible({ timeout: 20_000 });
  return { orderId, sellerName: seller.name };
}

test("the polling endpoint answers 404 for unknown and malformed codes, uncached", async ({ request }) => {
  const missing = await request.get("/api/tracking/BLZZZZZZZZZZ");
  expect(missing.status()).toBe(404);
  const malformed = await request.get("/api/tracking/not-a-code");
  expect(malformed.status()).toBe(404);
  expect(missing.headers()["cache-control"]).toContain("no-store");
});

// The paid-order tests below need the Vintém sandbox; the one above does not.
test.describe("paid orders", () => {
  test.beforeEach(async ({ request }) => {
    test.skip(!(await vintemIsUp(request)), "the Vintém sandbox is not running (start it from the vintem repository)");
  });

  test("a paid order follows its package live, from ready for pickup to delivered, without a reload", async ({
    page,
    request,
  }) => {
    const { orderId, sellerName } = await payNewOrder(page, request);

    const address = page.getByRole("region", { name: "Delivery address" });
    await expect(address).toContainText("Rua XV de Novembro, 123");
    await expect(address).toContainText("Centro, Curitiba – PR");
    await expect(address).toContainText("CEP 80010-000");

    // Shipping creates the package from order.confirmed; the page refreshes until it is there.
    const card = page.getByRole("region", { name: `Package from ${sellerName}` });
    await expect(card).toBeVisible({ timeout: 20_000 });
    await expect(card.getByText("Ready for pickup").first()).toBeVisible();
    await expect(card.getByRole("status")).toHaveText("Live: changes appear here as they happen.");
    await expect(card.getByText(/^BL[2-9A-HJ-NP-Z]{10}$/)).toBeVisible();

    const courier = await createCourier(request);
    const shipment = await claimPackageOf(request, courier, orderId);

    // Everything below arrives over the socket: the test never reloads the page.
    await expect(card.getByText("Courier assigned").first()).toBeVisible();

    await courierStep(request, courier, shipment, "pickup");
    await expect(card.getByText("On its way").first()).toBeVisible();

    await sendPosition(request, courier, shipment, { lat: -25.4284, lng: -49.2733, accuracyM: 12 });
    await expect(card.getByText("-25.42840, -49.27330")).toBeVisible();
    await expect(card).toContainText("±12 m");

    await courierStep(request, courier, shipment, "deliver");
    await expect(card.getByText("Delivered").first()).toBeVisible();
    await expect(card.getByText("-25.42840, -49.27330")).toHaveCount(0);
    await expect(card.getByRole("listitem")).toHaveText([/^Delivered/, /^On its way/, /^Courier assigned/, /^Ready for pickup/]);
    // Tracking is over: the connection line is empty and hidden.
    await expect(card.getByRole("status")).toHaveCount(0);
  });

  test("when the socket keeps failing, the page says so and keeps the package current by polling", async ({
    page,
    request,
  }) => {
    // Every tracking socket is closed by the "network" as soon as it opens, like a proxy that drops them.
    await page.routeWebSocket(/\/ws\/tracking\//, (socket) => socket.close({ code: 1011, reason: "blocked in test" }));
    const { orderId, sellerName } = await payNewOrder(page, request);

    const card = page.getByRole("region", { name: `Package from ${sellerName}` });
    await expect(card).toBeVisible({ timeout: 20_000 });
    // Failures after 0, 1 and 2 s of backoff: from the third one the page polls every 10 s.
    await expect(card.getByRole("status")).toHaveText("Live updates are unavailable; checking every 10 seconds.", {
      timeout: 15_000,
    });

    const courier = await createCourier(request);
    await claimPackageOf(request, courier, orderId);
    await expect(card.getByText("Courier assigned").first()).toBeVisible({ timeout: 15_000 });
  });
});
