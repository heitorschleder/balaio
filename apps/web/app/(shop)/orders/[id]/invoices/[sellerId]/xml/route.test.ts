import { createServer, type IncomingMessage, type Server, type ServerResponse } from "node:http";
import type { AddressInfo } from "node:net";
import { afterAll, beforeAll, beforeEach, describe, expect, it, vi } from "vitest";

const ORDER = "6f1c2a9e-0b7d-4c3e-9a51-2d8e4f6b7c10";
const SELLER = "00000000-0000-4000-b000-000000000001";
const KEY = "41261228374651000160550010000000011000000017";
const XML = '<?xml version="1.0" encoding="UTF-8"?><nfeProc><NFe/></nfeProc>';

let server: Server;
let reply: (req: IncomingMessage, res: ServerResponse) => void;
let seen: string[];
let GET: typeof import("./route").GET;

const call = (id: string, sellerId: string) =>
  GET(new Request(`http://web/orders/${id}/invoices/${sellerId}/xml`), { params: Promise.resolve({ id, sellerId }) });

const json = (res: ServerResponse, body: unknown) =>
  res.writeHead(200, { "content-type": "application/json" }).end(JSON.stringify(body));

const order = (invoices: unknown[] | null) => ({
  id: ORDER,
  status: "CONFIRMED",
  buyer: { name: "Ana Lima", email: "ana@example.com" },
  lines: [],
  totalMinor: 0,
  currency: "BRL",
  createdAt: "2026-12-01T12:00:00Z",
  ...(invoices ? { invoices } : {}),
});

const authorized = { sellerId: SELLER, sellerName: "Casa Aroma", status: "AUTHORIZED", series: 1, number: 1, accessKey: KEY };

/** Orders with one authorized invoice (null: invoicing off); `xml` answers the XML call. */
function orders(xml: (res: ServerResponse) => void, invoices: unknown[] | null = [authorized]) {
  reply = (req, res) => {
    if (req.url === `/orders/${ORDER}`) json(res, order(invoices));
    else if (req.url === `/orders/${ORDER}/invoices/${SELLER}/xml`) xml(res);
    else res.writeHead(404, { "content-type": "application/problem+json" }).end("{}");
  };
}

beforeAll(async () => {
  server = createServer((req, res) => {
    seen.push(req.url ?? "");
    reply(req, res);
  });
  await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", resolve));
  vi.stubEnv("ORDERS_URL", `http://127.0.0.1:${(server.address() as AddressInfo).port}`);
  vi.resetModules();
  ({ GET } = await import("./route"));
});

beforeEach(() => {
  seen = [];
});

afterAll(() => {
  vi.unstubAllEnvs();
  return new Promise<void>((resolve) => server.close(() => resolve()));
});

describe("GET /orders/[id]/invoices/[sellerId]/xml", () => {
  it("downloads the XML, named after the access key", async () => {
    orders((res) => res.writeHead(200, { "content-type": "application/xml" }).end(XML));
    const response = await call(ORDER, SELLER);
    expect(response.status).toBe(200);
    expect(response.headers.get("content-type")).toBe("application/xml");
    expect(response.headers.get("content-disposition")).toBe(`attachment; filename="nfe-${KEY}.xml"`);
    expect(response.headers.get("cache-control")).toContain("no-store");
    expect(await response.text()).toBe(XML);
  });

  it("finds the invoice when the seller id in the URL is in upper case", async () => {
    orders((res) => res.writeHead(200, { "content-type": "application/xml" }).end(XML));
    const response = await call(ORDER, SELLER.toUpperCase());
    expect(response.status).toBe(200);
    expect(response.headers.get("content-disposition")).toBe(`attachment; filename="nfe-${KEY}.xml"`);
  });

  it("answers 404 without calling orders for an id that is not a UUID", async () => {
    orders(() => {});
    expect((await call("..", SELLER)).status).toBe(404);
    expect((await call(ORDER, "../../carts")).status).toBe(404);
    expect(seen).toEqual([]);
  });

  it("answers 404 for an unknown order", async () => {
    reply = (_req, res) => res.writeHead(404).end();
    expect((await call(ORDER, SELLER)).status).toBe(404);
  });

  it("answers 404 when the order has no numbered invoice from that seller, without asking for XML", async () => {
    orders(() => {}, [{ sellerId: SELLER, sellerName: "Casa Aroma", status: "SKIPPED", reason: "NO_TAX_ID" }]);
    expect((await call(ORDER, SELLER)).status).toBe(404);
    orders(() => {}, null);
    expect((await call(ORDER, SELLER)).status).toBe(404);
    expect(seen).toEqual([`/orders/${ORDER}`, `/orders/${ORDER}`]);
  });

  it("answers 404 when orders has no XML for it", async () => {
    orders((res) => res.writeHead(404).end());
    expect((await call(ORDER, SELLER)).status).toBe(404);
  });

  it("answers 503 when Talão or orders fails", async () => {
    orders((res) => res.writeHead(503, { "retry-after": "5" }).end());
    const response = await call(ORDER, SELLER);
    expect(response.status).toBe(503);
    expect(response.headers.get("cache-control")).toContain("no-store");

    reply = (_req, res) => res.writeHead(500).end();
    expect((await call(ORDER, SELLER)).status).toBe(503);
  });
});
