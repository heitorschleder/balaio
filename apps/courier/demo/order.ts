import { randomUUID } from 'node:crypto';

/**
 * A real paid order for the demo, through the services' own APIs: a seller and a product in the
 * catalog, stock in orders, a cart, checkout, and Pix paid by Vintém's sandbox bank. The shipment the
 * courier sees comes from the order.confirmed event the orders service publishes.
 */

const CATALOG_URL = process.env.CATALOG_URL ?? 'http://localhost:8420';
const ORDERS_URL = process.env.ORDERS_URL ?? 'http://localhost:8421';
const VINTEM_URL = process.env.VINTEM_URL ?? 'http://localhost:8411';
const ADMIN = { Authorization: `Bearer ${process.env.BALAIO_ADMIN_TOKEN ?? 'sandbox-admin-token'}` };
/** Vintém's sample merchant, the one Balaio's compose file pays through. */
const VINTEM_KEY = process.env.VINTEM_API_KEY ?? 'vk_test_SamplePadariaCentralSandbox00001';

async function call<T>(method: string, url: string, body?: unknown, headers: Record<string, string> = {}): Promise<T> {
  const response = await fetch(url, {
    method,
    headers: { 'Content-Type': 'application/json', ...headers },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  if (!response.ok) throw new Error(`${method} ${url} answered ${response.status}: ${await response.text()}`);
  return (await response.json()) as T;
}

export async function vintemIsUp(): Promise<boolean> {
  try {
    return (await fetch(`${VINTEM_URL}/actuator/health`, { signal: AbortSignal.timeout(3_000) })).ok;
  } catch {
    return false;
  }
}

/** Places and pays (Pix) an order of one product from a new seller named `sellerName`; returns the order id. */
export async function placePaidPixOrder(sellerName: string): Promise<string> {
  const slug = `demo-${randomUUID().slice(0, 8)}`;
  const seller = await call<{ apiKey: string }>('POST', `${CATALOG_URL}/admin/sellers`, { slug, name: sellerName }, ADMIN);
  const product = await call<{ id: string }>(
    'POST',
    `${CATALOG_URL}/seller/products`,
    { sku: 'EVR-001', title: 'Queijo canastra meia cura 500 g', categorySlug: 'cozinha', priceMinor: 6890, currency: 'BRL', status: 'ACTIVE' },
    { Authorization: `Bearer ${seller.apiKey}` },
  );
  await call('PUT', `${ORDERS_URL}/admin/stock/${product.id}`, { available: 5 }, ADMIN);

  const cart = await call<{ id: string }>('POST', `${ORDERS_URL}/carts`);
  await call('PUT', `${ORDERS_URL}/carts/${cart.id}/items/${product.id}`, { quantity: 1 });
  const order = await call<{ id: string }>('POST', `${ORDERS_URL}/carts/${cart.id}/checkout`, {
    buyer: { name: 'Ana Lima', email: 'ana@example.com' },
    shippingAddress: {
      recipient: 'Ana Lima',
      street: 'Rua Mateus Leme',
      number: '1450',
      complement: 'Casa 2',
      district: 'São Francisco',
      city: 'Curitiba',
      state: 'PR',
      postalCode: '80530-010',
    },
  });
  await call('POST', `${ORDERS_URL}/orders/${order.id}/payments`, { method: 'PIX' }, { 'Idempotency-Key': `demo-${order.id}` });

  // Play the payer's bank: find the charge Vintém created for this order and pay it.
  const list = await call<{ data: { description: string; pix: { txid: string } | null }[] }>(
    'GET',
    `${VINTEM_URL}/payments?limit=50`,
    undefined,
    { Authorization: `Bearer ${VINTEM_KEY}` },
  );
  const charge = list.data.find((payment) => payment.description.includes(order.id) && payment.pix);
  if (!charge?.pix) throw new Error(`no Pix charge on Vintém for order ${order.id}`);
  await call('POST', `${VINTEM_URL}/sandbox/pix/${charge.pix.txid}/pay`);

  const deadline = Date.now() + 60_000;
  while (Date.now() < deadline) {
    const { status } = await call<{ status: string }>('GET', `${ORDERS_URL}/orders/${order.id}`);
    if (status === 'CONFIRMED') return order.id;
    await new Promise((resolve) => setTimeout(resolve, 500));
  }
  throw new Error(`order ${order.id} was not confirmed within 60 s of the Pix payment`);
}

const SHIPPING_URL = process.env.SHIPPING_URL ?? 'http://localhost:8422';

/** Packages waiting for any courier, oldest first, as the app's Available tab lists them. */
export async function waitingPackages(courierKey: string): Promise<{ id: string; sellerName: string }[]> {
  return call('GET', `${SHIPPING_URL}/courier/shipments/available?limit=100`, undefined, { Authorization: `Bearer ${courierKey}` });
}

/**
 * Has a dispatcher courier deliver every package still waiting, so the recording shows one package.
 * It writes delivery events on those sandbox orders, so the demo only does it when asked
 * (DEMO_CLEAR_AVAILABLE=1).
 */
export async function deliverWaitingPackages(dispatcherKey: string): Promise<number> {
  const auth = { Authorization: `Bearer ${dispatcherKey}` };
  let delivered = 0;
  for (let waiting = await waitingPackages(dispatcherKey); waiting.length > 0; waiting = await waitingPackages(dispatcherKey)) {
    for (const { id } of waiting) {
      await call('POST', `${SHIPPING_URL}/courier/shipments/${id}/claim`, undefined, auth);
      await call('POST', `${SHIPPING_URL}/courier/shipments/${id}/pickup`, undefined, auth);
      await call('POST', `${SHIPPING_URL}/courier/shipments/${id}/deliver`, undefined, auth);
      delivered++;
    }
  }
  return delivered;
}
