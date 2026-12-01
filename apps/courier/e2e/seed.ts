import { execFileSync } from 'node:child_process';
import { randomUUID } from 'node:crypto';
import path from 'node:path';

/**
 * Test data for the e2e run, made through the stack's own entry points: a courier through the operator
 * API, and a shipment by publishing the `order.confirmed` event the orders service would publish
 * (ADR 0008), so the test does not need a paid order in Vintém.
 */

export const SHIPPING_URL = process.env.SHIPPING_URL ?? 'http://localhost:8422';
const ADMIN_TOKEN = process.env.SHIPPING_ADMIN_TOKEN ?? 'sandbox-admin-token';
const REPO_ROOT = path.resolve(__dirname, '../../..');

export async function createCourier(name: string): Promise<string> {
  const response = await fetch(`${SHIPPING_URL}/admin/couriers`, {
    method: 'POST',
    headers: { Authorization: `Bearer ${ADMIN_TOKEN}`, 'Content-Type': 'application/json' },
    body: JSON.stringify({ name }),
  });
  if (response.status !== 201) {
    throw new Error(`creating a courier answered ${response.status}: ${await response.text()}`);
  }
  return ((await response.json()) as { apiKey: string }).apiKey;
}

/** Publishes order.confirmed for one package from `sellerName`; returns the order id. */
export function publishOrderConfirmed(sellerName: string): string {
  const orderId = randomUUID();
  const payload = {
    orderId,
    confirmedAt: new Date().toISOString(),
    buyer: { name: 'Ana Lima (sample)', email: 'ana@example.com' },
    shippingAddress: {
      recipient: 'Ana Lima (sample)',
      street: 'Rua das Flores',
      number: '120',
      complement: 'Apto 31',
      district: 'Centro',
      city: 'Curitiba',
      state: 'PR',
      postalCode: '80010000',
    },
    packages: [
      {
        sellerId: randomUUID(),
        sellerName,
        items: [{ productId: randomUUID(), sku: 'E2E-1', title: 'Café torrado 500 g (sample)', quantity: 2 }],
      },
    ],
  };
  const line = `message-id:${randomUUID()},message-type:order.confirmed\t${orderId}\t${JSON.stringify(payload)}\n`;
  execFileSync(
    'docker',
    [
      'compose', 'exec', '-T', 'kafka', '/opt/kafka/bin/kafka-console-producer.sh',
      '--bootstrap-server', 'localhost:9092', '--topic', 'balaio.orders.v1',
      '--property', 'parse.key=true', '--property', 'parse.headers=true',
    ],
    { cwd: REPO_ROOT, input: line, stdio: ['pipe', 'ignore', 'inherit'] },
  );
  return orderId;
}

/** Waits until shipping has turned the order into a shipment. */
export async function waitForShipment(orderId: string, timeoutMs = 30_000): Promise<{ trackingCode: string }> {
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    const response = await fetch(`${SHIPPING_URL}/orders/${orderId}/shipments`);
    const shipments = (await response.json()) as { trackingCode: string }[];
    if (shipments.length > 0) return shipments[0];
    await new Promise((r) => setTimeout(r, 500));
  }
  throw new Error(`no shipment for order ${orderId} after ${timeoutMs} ms`);
}

export async function tracking(code: string): Promise<{ status: string; currentPosition?: { lat: number; lng: number } }> {
  const response = await fetch(`${SHIPPING_URL}/tracking/${code}`);
  return response.json();
}

/** Claims, picks up and delivers the waiting package from `sellerName` as `courierKey`, so a run leaves nothing waiting. */
export async function deliverWaiting(courierKey: string, sellerName: string): Promise<void> {
  const auth = { Authorization: `Bearer ${courierKey}` };
  const waiting = (await (
    await fetch(`${SHIPPING_URL}/courier/shipments/available?limit=100`, { headers: auth })
  ).json()) as { id: string; sellerName: string }[];
  const shipment = waiting.find((s) => s.sellerName === sellerName);
  if (!shipment) throw new Error(`no waiting package from ${sellerName}`);
  for (const step of ['claim', 'pickup', 'deliver']) {
    const response = await fetch(`${SHIPPING_URL}/courier/shipments/${shipment.id}/${step}`, { method: 'POST', headers: auth });
    if (!response.ok) throw new Error(`${step} answered ${response.status}: ${await response.text()}`);
  }
}
