import { expect, test } from "@playwright/test";
import { randomUUID } from "node:crypto";
import {
  createProduct,
  createSeller,
  fillAddress,
  fillCard,
  payPixForOrder,
  placeOrder,
  SAMPLE_CPF,
  vintemIsUp,
} from "./sandbox";

/** A word no other product has, so search results belong to this test. */
const uniqueWord = () => `zx${randomUUID().slice(0, 6)}`;

test("search finds a published product, filters by category and opens it", async ({ page, request }) => {
  const word = uniqueWord();
  const seller = await createSeller(request);
  await createProduct(request, seller, { title: `Bule ${word}`, priceMinor: 6990 });
  await createProduct(request, seller, { title: `Chá ${word}`, priceMinor: 1490, categorySlug: "cafe" });

  await page.goto(`/?q=${word}`);
  await expect(page.getByRole("heading", { level: 1 })).toContainText("2 products");

  await page.getByRole("link", { name: /^Cozinha/ }).first().click();
  await expect(page.getByRole("heading", { level: 1 })).toContainText("1 product");
  await expect(page.getByRole("link", { name: "Remove the Cozinha filter" })).toBeVisible();

  await page.getByRole("link", { name: `Bule ${word}` }).click();
  await expect(page.getByRole("heading", { level: 1 })).toHaveText(`Bule ${word}`);
  await expect(page.getByText("R$ 69,90")).toBeVisible();
  await expect(page.getByRole("link", { name: seller.name })).toBeVisible();
});

test("a sample product shows its photos, the seller and a category icon", async ({ page, request }) => {
  await page.goto("/products/00000000-0000-4000-b200-000000000002");
  const main = page.getByRole("img", { name: "Sample image: Café moído para coado 250 g" });
  await expect(main).toBeVisible();
  await expect(page.getByText("Sample image, drawn for the sandbox catalog.")).toBeVisible();
  await page.getByRole("button", { name: "Show photo 2 of 2" }).click();
  await expect(page.getByRole("img", { name: "Sample image: Café moído para coado 250 g, close-up" })).toBeVisible();
  await expect(page.getByRole("button", { name: "Show photo 2 of 2" })).toHaveAttribute("aria-pressed", "true");
  await expect(page.getByRole("link", { name: "Casa Aroma (sample)" })).toBeVisible();

  const image = await request.get("/media/sample/ca-caf-002-1.svg");
  expect(image.status()).toBe(200);
  expect(image.headers()["content-type"]).toContain("image/svg+xml");
  expect((await request.get("/media/sample/..%2F..%2Fseller%2Fproducts")).status()).toBe(404);
});

test("a search with no results says how to proceed", async ({ page }) => {
  await page.goto(`/?q=${uniqueWord()}&category=cozinha`);
  await expect(page.getByText(/No products match/)).toBeVisible();
  await expect(page.getByRole("link", { name: "Clear the filters" })).toBeVisible();
});

test("an unknown product is not found", async ({ page }) => {
  await page.goto(`/products/${randomUUID()}`);
  await expect(page.getByRole("heading", { name: "Not found" })).toBeVisible();
});

test("checkout refuses more than the stock and keeps the cart", async ({ page, request }) => {
  const seller = await createSeller(request);
  const product = await createProduct(request, seller, { title: `Garrafa ${uniqueWord()}`, priceMinor: 9490, stock: 1 });

  await page.goto(`/products/${product}`);
  await page.getByLabel("Quantity").selectOption("2");
  await page.getByRole("button", { name: "Add to cart" }).click();
  await expect(page.getByText("Added to your cart.")).toBeVisible();
  await page.goto("/cart");
  await expect(page.getByRole("link", { name: /^Cart, 2 items$/ })).toBeVisible();
  await page.getByLabel("Full name").fill("Ana Lima");
  await page.getByLabel("Email").fill("ana@example.com");
  await page.getByLabel("CPF").fill(SAMPLE_CPF);
  await fillAddress(page);
  await page.getByRole("button", { name: "Place order" }).click();

  await expect(page.getByText(/not enough stock/)).toBeVisible();
  await expect(page).toHaveURL(/\/cart$/);
  await expect(page.getByLabel("Full name")).toHaveValue("Ana Lima");
  await expect(page.getByLabel("CPF")).toHaveValue(SAMPLE_CPF);
  await expect(page.getByLabel("CEP")).toHaveValue("80010-000");
  await expect(page.getByLabel("State")).toHaveValue("PR");
});

test("after checkout the cart leads back to the unpaid order, and the next add starts a new cart", async ({ page, request }) => {
  const seller = await createSeller(request);
  const product = await createProduct(request, seller, { title: `Coador ${uniqueWord()}`, priceMinor: 3490 });
  const orderId = await placeOrder(page, product);
  await expect(page.getByText(orderId)).toBeVisible();

  await page.goto("/cart");
  await page.getByRole("link", { name: "Open the order" }).click();
  await expect(page).toHaveURL(new RegExp(`/orders/${orderId}$`));

  await page.goto(`/products/${product}`);
  await page.getByRole("button", { name: "Add to cart" }).click();
  await expect(page.getByText("You have 1 of this product.")).toBeVisible();
});

// ".." itself is pinned in lib/ids.test.ts; browsers normalize it away before it reaches the app.
test("an order id that is not a UUID is not found", async ({ page }) => {
  await page.goto("/orders/not-an-order");
  await expect(page.getByRole("heading", { name: "Not found" })).toBeVisible();
});

test.describe("payments through Vintém", () => {
  test.beforeEach(async ({ request }) => {
    test.skip(!(await vintemIsUp(request)), "the Vintém sandbox is not running (start it from the vintem repository)");
  });

  test("a declined card, then another card on the same page, confirms the order once", async ({ page, request }) => {
    const seller = await createSeller(request);
    const product = await createProduct(request, seller, { title: `Prensa ${uniqueWord()}`, priceMinor: 8990 });
    const orderId = await placeOrder(page, product);
    await expect(page.getByText("Awaiting payment")).toBeVisible();

    // Declined as do_not_honor, or as risk_declined once Vintém's velocity rule has seen this card often.
    await fillCard(page, "4000 0000 0007 0005");
    await page.getByRole("button", { name: "Pay by card" }).click();
    await expect(page.getByText(/The last card was declined/)).toBeVisible();
    await expect(page.getByLabel("Name on card")).toHaveValue("Ana Lima");
    await expect(page.getByLabel("Card number")).toHaveValue("");

    await page.getByLabel("Card number").fill("4111 1111 1111 1111");
    await page.getByLabel("Security code").fill("123");
    await page.getByRole("button", { name: "Pay by card" }).click();
    await expect(page.getByText("Confirmed", { exact: true })).toBeVisible({ timeout: 20_000 });
    await expect(page.getByText("Paid by card.")).toBeVisible();

    const order = await (await request.get(`${process.env.ORDERS_URL ?? "http://localhost:8421"}/orders/${orderId}`)).json();
    expect(order.status).toBe("CONFIRMED");
  });

  test("Pix shows a code and confirms when the bank pays", async ({ page, request }) => {
    const seller = await createSeller(request);
    const product = await createProduct(request, seller, { title: `Moedor ${uniqueWord()}`, priceMinor: 12990 });
    const orderId = await placeOrder(page, product);

    await page.getByLabel("Pix").check();
    await page.getByRole("button", { name: "Pay by Pix" }).click();
    await expect(page.getByRole("heading", { name: "Pay with Pix" })).toBeVisible({ timeout: 20_000 });
    await expect(page.getByLabel("Pix code")).toHaveValue(/^000201/);

    await payPixForOrder(request, orderId);
    // The page refreshes itself; the reconciler sees the Pix within about 5 seconds.
    await expect(page.getByText("Paid by Pix.")).toBeVisible({ timeout: 30_000 });
  });
});

test("storefront pages render on the server without errors", async ({ page, request }) => {
  // A broken Suspense fallback renders fine after hydration, so check the server's status and HTML.
  for (const path of ["/", "/?q=cafe", "/sellers/casa-aroma", "/products/00000000-0000-4000-b200-000000000002", "/cart"]) {
    const response = await page.goto(path);
    expect(response?.status(), path).toBe(200);
    const html = await (await request.get(path)).text();
    expect(html, path).toContain('role="search"');
  }
});
