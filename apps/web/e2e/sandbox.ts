import { expect, type APIRequestContext, type Page } from "@playwright/test";
import { randomUUID } from "node:crypto";

export const CATALOG_URL = process.env.CATALOG_URL ?? "http://localhost:8420";
export const ORDERS_URL = process.env.ORDERS_URL ?? "http://localhost:8421";
export const VINTEM_URL = process.env.VINTEM_URL ?? "http://localhost:8411";
const ADMIN_TOKEN = process.env.BALAIO_ADMIN_TOKEN ?? "sandbox-admin-token";
/** Vintém's sample merchant, the one Balaio's compose file pays through. */
const VINTEM_KEY = process.env.VINTEM_API_KEY ?? "vk_test_SamplePadariaCentralSandbox00001";

export interface Seller {
  slug: string;
  name: string;
  apiKey: string;
}

/** A fresh seller, so tests never share products or stock. Demos pass a display name. */
export async function createSeller(request: APIRequestContext, displayName?: string): Promise<Seller> {
  const slug = `e2e-${randomUUID().slice(0, 8)}`;
  const name = displayName ?? `E2E Loja ${slug.slice(4)}`;
  const response = await request.post(`${CATALOG_URL}/admin/sellers`, {
    headers: { Authorization: `Bearer ${ADMIN_TOKEN}` },
    data: { slug, name },
  });
  expect(response.ok(), `create seller → ${response.status()}`).toBeTruthy();
  return { slug, name, apiKey: (await response.json()).apiKey };
}

/** An active product with stock, found by search once the indexer has caught up. */
export async function createProduct(
  request: APIRequestContext,
  seller: Seller,
  {
    title,
    priceMinor,
    stock = 10,
    categorySlug = "cozinha",
    sku = `E2E-${randomUUID().slice(0, 8)}`,
  }: { title: string; priceMinor: number; stock?: number; categorySlug?: string; sku?: string },
): Promise<string> {
  const response = await request.post(`${CATALOG_URL}/seller/products`, {
    headers: { Authorization: `Bearer ${seller.apiKey}` },
    data: { sku, title, categorySlug, priceMinor, currency: "BRL", status: "ACTIVE" },
  });
  expect(response.ok(), `create product → ${response.status()}`).toBeTruthy();
  const id: string = (await response.json()).id;
  const stocked = await request.put(`${ORDERS_URL}/admin/stock/${id}`, {
    headers: { Authorization: `Bearer ${ADMIN_TOKEN}` },
    data: { available: stock },
  });
  expect(stocked.ok(), `set stock → ${stocked.status()}`).toBeTruthy();
  await expect
    .poll(
      async () => {
        const result = await (await request.get(`${CATALOG_URL}/search?seller=${seller.slug}&size=50`)).json();
        return (result.items as { id: string }[]).some((item) => item.id === id);
      },
      { timeout: 15_000, message: `product ${id} reaches the search index` },
    )
    .toBe(true);
  return id;
}

export async function vintemIsUp(request: APIRequestContext): Promise<boolean> {
  try {
    return (await request.get(`${VINTEM_URL}/actuator/health`, { timeout: 3_000 })).ok();
  } catch {
    return false;
  }
}

/** Plays the payer's bank: pays the Pix charge Vintém created for this order. */
export async function payPixForOrder(request: APIRequestContext, orderId: string): Promise<void> {
  const list = await request.get(`${VINTEM_URL}/payments?limit=50`, { headers: { Authorization: `Bearer ${VINTEM_KEY}` } });
  expect(list.ok()).toBeTruthy();
  const payments: { description: string; pix: { txid: string } | null }[] = (await list.json()).data;
  const charge = payments.find((payment) => payment.description.includes(orderId) && payment.pix);
  expect(charge, `Pix charge for order ${orderId}`).toBeTruthy();
  const paid = await request.post(`${VINTEM_URL}/sandbox/pix/${charge!.pix!.txid}/pay`);
  expect(paid.ok(), `pay Pix → ${paid.status()}`).toBeTruthy();
}

/** Adds a product to a new cart and places the order; returns the order id. */
export async function placeOrder(page: Page, productId: string, quantity = 1): Promise<string> {
  await page.goto(`/products/${productId}`);
  await page.getByLabel("Quantity").selectOption(String(quantity));
  await page.getByRole("button", { name: "Add to cart" }).click();
  await expect(page.getByText("Added to your cart.")).toBeVisible();
  await page.goto("/cart");
  await page.getByLabel("Full name").fill("Ana Lima");
  await page.getByLabel("Email").fill("ana@example.com");
  await fillAddress(page);
  await page.getByRole("button", { name: "Place order" }).click();
  await expect(page).toHaveURL(/\/orders\/[0-9a-f-]{36}$/);
  return page.url().split("/").pop()!;
}

/** A sample delivery address; the orders service requires one at checkout. */
export async function fillAddress(page: Page) {
  await page.getByLabel("CEP").fill("80010-000");
  await page.getByLabel("State").selectOption("PR");
  await page.getByLabel("City").fill("Curitiba");
  await page.getByLabel("District").fill("Centro");
  await page.getByLabel("Street").fill("Rua XV de Novembro");
  await page.getByLabel("Number").fill("123");
}

export async function fillCard(page: Page, number: string) {
  await page.getByLabel("Card number").fill(number);
  await page.getByLabel("Expiry (MM/YY)").fill("12/30");
  await page.getByLabel("Security code").fill("123");
  await page.getByLabel("Name on card").fill("Ana Lima");
}

export async function signInAsSeller(page: Page, seller: Seller) {
  await page.goto("/seller/login");
  await page.getByLabel("API key").fill(seller.apiKey);
  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(page).toHaveURL(/\/seller\/products$/);
}
