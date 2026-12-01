import { createServer, type Server, type ServerResponse } from "node:http";
import type { AddressInfo } from "node:net";
import { afterAll, beforeAll, describe, expect, it, vi } from "vitest";

let server: Server;
let reply: (res: ServerResponse) => void;
let GET: typeof import("./route").GET;

const call = (code: string) => GET(new Request(`http://web/api/tracking/${code}`), { params: Promise.resolve({ code }) });

beforeAll(async () => {
  server = createServer((_req, res) => reply(res));
  await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", resolve));
  vi.stubEnv("SHIPPING_URL", `http://127.0.0.1:${(server.address() as AddressInfo).port}`);
  vi.resetModules();
  ({ GET } = await import("./route"));
});

afterAll(() => {
  vi.unstubAllEnvs();
  return new Promise<void>((resolve) => server.close(() => resolve()));
});

describe("GET /api/tracking/[code]", () => {
  it("answers 503, uncached, when shipping fails", async () => {
    reply = (res) => res.writeHead(500).end();
    const response = await call("BLAAAAAAAAAA");
    expect(response.status).toBe(503);
    expect(response.headers.get("cache-control")).toContain("no-store");
  });

  it("answers 404 when shipping does not know the code", async () => {
    reply = (res) => res.writeHead(404).end();
    expect((await call("BLAAAAAAAAAA")).status).toBe(404);
  });

  it("returns the package, uncached", async () => {
    const body = {
      trackingCode: "BLAAAAAAAAAA",
      status: "ASSIGNED",
      sellerName: "Casa Aroma",
      destination: { city: "Curitiba", state: "PR" },
      items: [],
      timeline: [],
      updatedAt: "2026-11-30T12:00:00Z",
    };
    reply = (res) => res.writeHead(200, { "content-type": "application/json" }).end(JSON.stringify(body));
    const response = await call("BLAAAAAAAAAA");
    expect(response.status).toBe(200);
    expect(response.headers.get("cache-control")).toContain("no-store");
    expect(await response.json()).toEqual(body);
  });
});
