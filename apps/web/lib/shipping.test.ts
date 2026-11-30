import { createServer, type Server, type ServerResponse } from "node:http";
import type { AddressInfo } from "node:net";
import { afterAll, beforeAll, describe, expect, it } from "vitest";
import { loadTracking } from "./shipping";

const ORDER = "6f1c2c8e-1d2a-4c55-9a0e-3d1f2b9a7c10";
let server: Server;
let routes: Record<string, (res: ServerResponse) => void> = {};
let baseUrl: string;

const json = (body: unknown) => (res: ServerResponse) =>
  res.writeHead(200, { "content-type": "application/json" }).end(JSON.stringify(body));

const view = (trackingCode: string, sellerName: string) => ({
  trackingCode,
  status: "READY_FOR_PICKUP",
  sellerName,
  destination: { city: "Curitiba", state: "PR" },
  items: [],
  timeline: [],
  updatedAt: "2026-11-30T12:00:00Z",
});

beforeAll(async () => {
  server = createServer((req, res) => (routes[req.url ?? ""] ?? ((r: ServerResponse) => r.writeHead(404).end()))(res));
  await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", resolve));
  baseUrl = `http://127.0.0.1:${(server.address() as AddressInfo).port}`;
});

afterAll(() => new Promise<void>((resolve) => server.close(() => resolve())));

describe("loadTracking", () => {
  it("reads each package of the order, in the order shipping lists them", async () => {
    routes = {
      [`/orders/${ORDER}/shipments`]: json([
        { trackingCode: "BLAAAAAAAAAA", sellerName: "Casa Aroma", status: "READY_FOR_PICKUP" },
        { trackingCode: "BLBBBBBBBBBB", sellerName: "Fio Cru", status: "READY_FOR_PICKUP" },
      ]),
      "/tracking/BLAAAAAAAAAA": json(view("BLAAAAAAAAAA", "Casa Aroma")),
      "/tracking/BLBBBBBBBBBB": json(view("BLBBBBBBBBBB", "Fio Cru")),
    };

    const result = await loadTracking(ORDER, { baseUrl });

    expect(result).toEqual({
      ok: true,
      shipments: [view("BLAAAAAAAAAA", "Casa Aroma"), view("BLBBBBBBBBBB", "Fio Cru")],
    });
  });

  it("returns no packages while the confirmation is still on its way to shipping", async () => {
    routes = { [`/orders/${ORDER}/shipments`]: json([]) };
    expect(await loadTracking(ORDER, { baseUrl })).toEqual({ ok: true, shipments: [] });
  });

  it("reports shipping as unavailable instead of throwing", async () => {
    routes = { [`/orders/${ORDER}/shipments`]: (res) => res.writeHead(503).end() };
    expect(await loadTracking(ORDER, { baseUrl })).toEqual({ ok: false });
    expect(await loadTracking(ORDER, { baseUrl: "http://127.0.0.1:1" })).toEqual({ ok: false });
  });
});
