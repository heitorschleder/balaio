import { expect, test, type Page } from "@playwright/test";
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
  signInAsSeller,
  vintemIsUp,
} from "./sandbox";

/**
 * Captures every screen at phone and desktop widths into e2e/screenshots/ for the design review
 * (docs/DESIGN-RULES.md §10). Off by default: SCREENSHOTS=1 npx playwright test screenshots.
 */
test.skip(!process.env.SCREENSHOTS, "set SCREENSHOTS=1 to capture screens");
test.describe.configure({ mode: "serial" });

async function capture(page: Page, name: string) {
  await expect(page.getByText("Loading…")).toHaveCount(0);
  for (const width of [390, 1440]) {
    await page.setViewportSize({ width, height: 900 });
    await page.screenshot({ path: `e2e/screenshots/${name}-${width}.png`, fullPage: true });
  }
}

test("storefront screens", async ({ page, request }) => {
  const seller = await createSeller(request);
  const product = await createProduct(request, seller, { title: "Bule de ágata 1 L", priceMinor: 6990 });

  await page.goto("/?q=cafe");
  await capture(page, "01-search");
  await page.goto("/?q=nada-por-aqui&category=cozinha");
  await capture(page, "02-search-empty");
  await page.goto("/sellers/casa-aroma");
  await capture(page, "03-seller");
  await page.goto("/products/00000000-0000-4000-b200-000000000002");
  await capture(page, "04-product");
  await page.goto("/cart");
  await capture(page, "05-cart-empty");

  await placeOrder(page, product, 2);
  await expect(page.getByRole("heading", { name: "Pay" })).toBeVisible();
  await capture(page, "07-order-awaiting");
  await page.goto("/products/00000000-0000-4000-b200-000000000003");
  await page.getByRole("button", { name: "Add to cart" }).click();
  await expect(page.getByText("Added to your cart.")).toBeVisible();
  await capture(page, "04b-product-added");
  await page.goto("/cart");
  await capture(page, "06-cart");
});

test("tracking screens", async ({ page, request }) => {
  test.skip(!(await vintemIsUp(request)), "the Vintém sandbox is not running");
  const seller = await createSeller(request);
  const product = await createProduct(request, seller, { title: "Chaleira esmaltada 2 L", priceMinor: 15990 });
  const orderId = await placeOrder(page, product);
  await fillCard(page, freshApprovedCard());
  await page.getByRole("button", { name: "Pay by card" }).click();
  const card = page.getByRole("region", { name: `Package from ${seller.name}` });
  await expect(card.getByText("Live: changes appear here as they happen.")).toBeVisible({ timeout: 20_000 });
  await capture(page, "08-order-ready-for-pickup");

  const courier = await createCourier(request);
  const shipment = await claimPackageOf(request, courier, orderId);
  await courierStep(request, courier, shipment, "pickup");
  await sendPosition(request, courier, shipment, { lat: -25.4284, lng: -49.2733, accuracyM: 12 });
  await expect(card.getByText("-25.42840, -49.27330")).toBeVisible();
  await capture(page, "08b-order-on-its-way");
  await courierStep(request, courier, shipment, "deliver");
  await expect(card.getByText("Delivered").first()).toBeVisible();
  await capture(page, "08c-order-delivered");
});

test("seller screens", async ({ page, request }) => {
  await page.goto("/seller/login");
  await capture(page, "10-seller-login");
  const seller = await createSeller(request);
  await signInAsSeller(page, seller);
  await capture(page, "11-seller-products-empty");
  await page.goto("/seller/products/new");
  await page.getByRole("button", { name: "Create product" }).click();
  await expect(page.getByText("Check the highlighted fields.")).toBeVisible();
  await capture(page, "12-seller-new-errors");
  await signInAsSeller(page, { ...seller, apiKey: "bk_test_SampleCasaAromaSandbox0000000001" });
  await capture(page, "13-seller-products");
  await page.getByRole("link", { name: "Bule de ágata 1 L" }).first().click();
  await capture(page, "14-seller-edit");
});
