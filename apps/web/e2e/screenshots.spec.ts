import { expect, test, type Page } from "@playwright/test";
import {
  claimPackageOf,
  courierStep,
  createCourier,
  createProduct,
  createSeller,
  ensureStock,
  fillAddress,
  fillCard,
  freshApprovedCard,
  placeOrder,
  SAMPLE_COFFEE,
  sendPosition,
  signInAsSeller,
  talaoIsWired,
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

test("seller order screens", async ({ page, request }) => {
  const seller = await createSeller(request, "Casa do Barro (sample)");
  await signInAsSeller(page, seller);
  await page.goto("/seller/orders");
  await capture(page, "15-seller-orders-empty");
  const jar = await createProduct(request, seller, { title: "Moringa de barro 2 L", priceMinor: 8990 });
  const cup = await createProduct(request, seller, { title: "Caneca esmaltada", priceMinor: 3490 });
  await placeOrder(page, jar, 1);
  await placeOrder(page, cup, 3);
  const cancelled = await placeOrder(page, jar, 2);
  await page.goto(`/orders/${cancelled}`);
  await page.getByRole("button", { name: "Cancel order" }).click();
  await page.getByRole("button", { name: "Cancel order" }).last().click().catch(() => {});
  await signInAsSeller(page, seller);
  await page.goto("/seller/orders");
  await capture(page, "16-seller-orders");
});

test("seller stock screens", async ({ page, request }) => {
  const seller = await createSeller(request, "Casa do Barro (sample)");
  await signInAsSeller(page, seller);
  await page.goto("/seller/stock");
  await capture(page, "19-seller-stock-empty");
  const jar = await createProduct(request, seller, { title: "Moringa de barro 2 L", priceMinor: 8990, stock: 12 });
  await createProduct(request, seller, { title: "Caneca esmaltada", priceMinor: 3490, stock: 0 });
  await createProduct(request, seller, { title: "Travessa de cerâmica", priceMinor: 12900, stock: 4 });
  await placeOrder(page, jar, 2);
  await page.goto("/seller/stock");
  await capture(page, "20-seller-stock");
  await page.goto(`/seller/stock/${jar}`);
  await page.getByLabel("Units").fill("6");
  await page.getByLabel("Reason").fill("Delivery from the pottery");
  await page.getByRole("button", { name: "Save change" }).click();
  await expect(page.getByText("Received 6 units.", { exact: false })).toBeVisible();
  await page.getByText("Write off").click();
  await page.getByLabel("Units").fill("1");
  await page.getByLabel("Reason").fill("Cracked glaze");
  await page.getByRole("button", { name: "Save change" }).click();
  await expect(page.getByText("Wrote off 1 unit.", { exact: false })).toBeVisible();
  await capture(page, "21-seller-stock-product");
  await page.getByText("Write off").click();
  await page.getByLabel("Units").fill("0");
  await page.getByRole("button", { name: "Save change" }).click();
  await expect(page.getByText("Check the highlighted fields.")).toBeVisible();
  await capture(page, "22-seller-stock-errors");
});

test("checkout CPF screen", async ({ page, request }) => {
  const seller = await createSeller(request);
  const product = await createProduct(request, seller, { title: "Coador de pano", priceMinor: 1990 });
  await page.goto(`/products/${product}`);
  await page.getByRole("button", { name: "Add to cart" }).click();
  await expect(page.getByText("Added to your cart.")).toBeVisible();
  await page.goto("/cart");
  await page.getByLabel("Full name").fill("Ana Lima");
  await page.getByLabel("Email").fill("ana@example.com");
  // One digit off: the screen shows the field, its hint and the refusal.
  await page.getByLabel("CPF").fill("529.982.247-26");
  await fillAddress(page);
  await page.getByRole("button", { name: "Place order" }).click();
  await expect(page.getByText("Check the CPF: it has 11 digits and they must match.")).toBeVisible();
  await capture(page, "18-checkout-cpf");
});

test("invoice screens", async ({ page, request }) => {
  test.skip(!talaoIsWired(), "set E2E_TALAO=1 when Talão runs and Balaio's orders service has TALAO_URL");
  test.skip(!(await vintemIsUp(request)), "the Vintém sandbox is not running");
  await ensureStock(request, SAMPLE_COFFEE, 1);
  await placeOrder(page, SAMPLE_COFFEE);
  await fillCard(page, freshApprovedCard());
  await page.getByRole("button", { name: "Pay by card" }).click();
  const invoice = page.getByRole("region", { name: "Invoice from Casa Aroma (sample)" });
  await expect(invoice.getByText("Authorized")).toBeVisible({ timeout: 30_000 });
  await capture(page, "17-order-invoice");
});

test("buyer account screens", async ({ page, request }) => {
  const seller = await createSeller(request);
  const product = await createProduct(request, seller, { title: "Moedor manual de café", priceMinor: 18990 });

  await page.goto("/account/sign-in");
  await capture(page, "40-account-sign-in");
  await page.goto("/account/sign-up");
  await page.getByLabel("Full name").fill("Beatriz Ramos");
  await page.getByLabel("Email").fill(`beatriz-${Date.now()}@example.com`);
  await page.getByLabel("Password").fill("correct horse battery");
  await page.getByRole("button", { name: "Create account" }).click();
  await expect(page).toHaveURL(/\/account\/orders$/);
  await capture(page, "41-my-orders-empty");

  // The first order fills in CPF and address once; the second checkout starts from them.
  for (const step of ["first", "second"]) {
    await page.goto(`/products/${product}`);
    await page.getByRole("button", { name: "Add to cart" }).click();
    await expect(page.getByText("Added to your cart.")).toBeVisible();
    await page.goto("/cart");
    if (step === "second") break;
    await page.getByLabel("CPF").fill("529.982.247-25");
    await fillAddress(page);
    await page.getByRole("button", { name: "Place order" }).click();
    await expect(page).toHaveURL(/\/orders\/[0-9a-f-]{36}$/);
  }
  await page.setViewportSize({ width: 1440, height: 900 });
  await capture(page, "42-checkout-prefilled");
  await page.goto("/account/orders");
  await capture(page, "43-my-orders");
});
