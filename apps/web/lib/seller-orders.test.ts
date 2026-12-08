import { createServer, type Server, type ServerResponse } from "node:http";
import type { AddressInfo } from "node:net";
import { afterAll, beforeAll, describe, expect, it } from "vitest";
import { loadShipmentStates, shipmentFor } from "./seller-orders";
import type { OrderShipment } from "./types";

const SELLER = "0b7c2f1e-6a51-4f0e-9d2a-1c3e5f7a9b11";
const OTHER = "9e8d7c6b-5a49-4f38-8b27-160f5e4d3c22";
const ORDER_1 = "6f1c2c8e-1d2a-4c55-9a0e-3d1f2b9a7c10";
const ORDER_2 = "7a2d3d9f-2e3b-4d66-8b1f-4e2a3c0b8d21";

let server: Server;
let routes: Record<string, (res: ServerResponse) => void> = {};
let baseUrl: string;

const json = (body: unknown) => (res: ServerResponse) =>
  res.writeHead(200, { "content-type": "application/json" }).end(JSON.stringify(body));

const shipment = (sellerId: string, status: OrderShipment["status"], code = "BLAAAAAAAAAA"): OrderShipment => ({
  trackingCode: code,
  sellerId,
  sellerName: sellerId === SELLER ? "Casa Aroma" : "Fio Cru",
  status,
});

beforeAll(async () => {
  server = createServer((req, res) => (routes[req.url ?? ""] ?? ((r: ServerResponse) => r.writeHead(404).end()))(res));
  await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", resolve));
  baseUrl = `http://127.0.0.1:${(server.address() as AddressInfo).port}`;
});

afterAll(() => new Promise<void>((resolve) => server.close(() => resolve())));

describe("shipmentFor", () => {
  it("picks the seller's own package by seller id", () => {
    const list = [shipment(OTHER, "DELIVERED", "BLBBBBBBBBBB"), shipment(SELLER, "PICKED_UP")];
    expect(shipmentFor(list, SELLER)?.status).toBe("PICKED_UP");
  });

  it("is null when the seller has no package in the order yet", () => {
    expect(shipmentFor([shipment(OTHER, "DELIVERED")], SELLER)).toBeNull();
    expect(shipmentFor([], SELLER)).toBeNull();
  });
});

describe("loadShipmentStates", () => {
  it("says when the seller's package goes back to them after a refund", async () => {
    routes = { [`/orders/${ORDER_1}/shipments`]: json([{ ...shipment(SELLER, "PICKED_UP"), returnToSeller: true }]) };

    const states = await loadShipmentStates([ORDER_1], SELLER, { baseUrl });

    expect(states?.get(ORDER_1)).toEqual({ status: "PICKED_UP", returnToSeller: true });
  });

  it("maps each order to the seller's package status, or null when none exists yet", async () => {
    routes = {
      [`/orders/${ORDER_1}/shipments`]: json([shipment(OTHER, "DELIVERED", "BLBBBBBBBBBB"), shipment(SELLER, "ASSIGNED")]),
      [`/orders/${ORDER_2}/shipments`]: json([]),
    };

    const states = await loadShipmentStates([ORDER_1, ORDER_2], SELLER, { baseUrl });

    expect(states).toEqual(
      new Map([
        [ORDER_1, { status: "ASSIGNED", returnToSeller: false }],
        [ORDER_2, null],
      ]),
    );
  });

  it("asks nothing when there are no orders", async () => {
    routes = {};
    expect(await loadShipmentStates([], SELLER, { baseUrl })).toEqual(new Map());
  });

  it("is null as a whole when shipping fails, so the page can say so", async () => {
    routes = {
      [`/orders/${ORDER_1}/shipments`]: json([shipment(SELLER, "ASSIGNED")]),
      [`/orders/${ORDER_2}/shipments`]: (res) => res.writeHead(503).end(),
    };

    expect(await loadShipmentStates([ORDER_1, ORDER_2], SELLER, { baseUrl })).toBeNull();
  });

  it("is null when shipping answers something that is not JSON", async () => {
    routes = {
      [`/orders/${ORDER_1}/shipments`]: (res) => res.writeHead(200, { "content-type": "text/html" }).end("<html>"),
    };

    expect(await loadShipmentStates([ORDER_1], SELLER, { baseUrl })).toBeNull();
  });

  it("is null when shipping cannot be reached", async () => {
    expect(await loadShipmentStates([ORDER_1], SELLER, { baseUrl: "http://127.0.0.1:1" })).toBeNull();
  });
});
