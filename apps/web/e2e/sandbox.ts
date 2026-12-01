import { expect, type APIRequestContext, type Page } from "@playwright/test";
import { randomUUID } from "node:crypto";

export const CATALOG_URL = process.env.CATALOG_URL ?? "http://localhost:8420";
export const ORDERS_URL = process.env.ORDERS_URL ?? "http://localhost:8421";
export const SHIPPING_URL = process.env.SHIPPING_URL ?? "http://localhost:8422";
export const VINTEM_URL = process.env.VINTEM_URL ?? "http://localhost:8411";
const ADMIN_TOKEN = process.env.BALAIO_ADMIN_TOKEN ?? "sandbox-admin-token";
/** Vintém's sample merchant, the one Balaio's compose file pays through. */
const VINTEM_KEY = process.env.VINTEM_API_KEY ?? "vk_test_SamplePadariaCentralSandbox00001";

/** A CPF whose check digits match (a well-known test number, not a person's); the checkout asks for one. */
export const SAMPLE_CPF = "529.982.247-25";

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

/** Casa Aroma (sample) and its "Café em grãos descafeinado 250 g": a seller with a fiscal profile, so its sales are invoiced. */
export const SAMPLE_SELLER_ID = "00000000-0000-4000-b000-000000000001";
export const SAMPLE_COFFEE = "00000000-0000-4000-b200-000000000003";

/** Receives stock for a sample product when earlier runs have sold it below `atLeast`. */
export async function ensureStock(request: APIRequestContext, productId: string, atLeast: number): Promise<void> {
  const headers = { Authorization: `Bearer ${ADMIN_TOKEN}` };
  const stock = await (await request.get(`${ORDERS_URL}/admin/stock/${productId}`, { headers })).json();
  if (stock.available >= atLeast) return;
  const received = await request.post(`${ORDERS_URL}/admin/stock/${productId}/adjustments`, {
    headers: { ...headers, "Idempotency-Key": `e2e-restock-${randomUUID()}` },
    data: { delta: 20, reason: "e2e restock" },
  });
  expect(received.ok(), `restock → ${received.status()}`).toBeTruthy();
}

/**
 * Whether the stack issues invoices: set E2E_TALAO=1 when Balaio's orders service runs with TALAO_URL
 * and Talão is up (README "Invoices with Talão"). The orders API cannot tell from outside before an order is paid.
 */
export const talaoIsWired = () => Boolean(process.env.E2E_TALAO);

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
  await page.getByLabel("CPF").fill(SAMPLE_CPF);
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

/**
 * A Luhn-valid card number Vintém's sandbox approves, new on every run. Vintém's antifraud counts a
 * card's uses across runs (card_velocity), so a shared test card would be declined on later recordings.
 */
export function freshApprovedCard(): string {
  const digits = [4, 2, ...Array.from({ length: 13 }, () => Math.floor(Math.random() * 10))];
  digits[14] = 1; // never ends in 0005 or 0051, the sandbox's decline numbers
  let sum = 0;
  for (let i = 0; i < 15; i++) {
    const fromRight = 15 - i; // position counted from the check digit, which is position 0
    const d = digits[i]!;
    sum += fromRight % 2 === 1 ? (d * 2 > 9 ? d * 2 - 9 : d * 2) : d;
  }
  return [...digits, (10 - (sum % 10)) % 10].join("");
}

export interface Courier {
  name: string;
  auth: { Authorization: string };
}

/** A new courier, so a test never competes with the sample courier or other runs for a package. */
export async function createCourier(request: APIRequestContext): Promise<Courier> {
  const name = `E2E Courier ${randomUUID().slice(0, 8)}`;
  const response = await request.post(`${SHIPPING_URL}/admin/couriers`, {
    headers: { Authorization: `Bearer ${ADMIN_TOKEN}` },
    data: { name },
  });
  expect(response.ok(), `create courier → ${response.status()}`).toBeTruthy();
  return { name, auth: { Authorization: `Bearer ${(await response.json()).apiKey}` } };
}

/**
 * Claims the order's package as this courier and returns the shipment id. The waiting list shows the
 * seller, not the tracking code, so a candidate from the right seller is claimed and, if its code is
 * not this order's, given back (the sample sellers have packages from other runs waiting too).
 */
export async function claimPackageOf(request: APIRequestContext, courier: Courier, orderId: string): Promise<string> {
  let order: { trackingCode: string; sellerName: string } | undefined;
  await expect
    .poll(
      async () => {
        order = (await (await request.get(`${SHIPPING_URL}/orders/${orderId}/shipments`)).json())[0];
        return order;
      },
      { timeout: 15_000, message: `order ${orderId} has a package` },
    )
    .toBeTruthy();
  const available: { id: string; sellerName: string; readySince: string }[] = await (
    await request.get(`${SHIPPING_URL}/courier/shipments/available?limit=100`, { headers: courier.auth })
  ).json();
  const candidates = available
    .filter((shipment) => shipment.sellerName === order!.sellerName)
    .sort((a, b) => b.readySince.localeCompare(a.readySince));
  for (const candidate of candidates) {
    const claimed = await request.post(`${SHIPPING_URL}/courier/shipments/${candidate.id}/claim`, { headers: courier.auth });
    if (!claimed.ok()) continue;
    if ((await claimed.json()).trackingCode === order!.trackingCode) return candidate.id;
    await request.post(`${SHIPPING_URL}/courier/shipments/${candidate.id}/release`, { headers: courier.auth });
  }
  throw new Error(`no waiting package of order ${orderId} among ${candidates.length} from ${order!.sellerName}`);
}

/** Plays the courier app on a claimed package. */
export async function courierStep(
  request: APIRequestContext,
  courier: Courier,
  shipmentId: string,
  step: "pickup" | "deliver",
): Promise<void> {
  const response = await request.post(`${SHIPPING_URL}/courier/shipments/${shipmentId}/${step}`, { headers: courier.auth });
  expect(response.ok(), `${step} → ${response.status()}`).toBeTruthy();
}

export async function sendPosition(
  request: APIRequestContext,
  courier: Courier,
  shipmentId: string,
  point: { lat: number; lng: number; accuracyM?: number },
): Promise<void> {
  const response = await request.post(`${SHIPPING_URL}/courier/shipments/${shipmentId}/positions`, {
    headers: courier.auth,
    data: { positions: [{ ...point, recordedAt: new Date().toISOString() }] },
  });
  expect(response.ok(), `positions → ${response.status()}`).toBeTruthy();
}
