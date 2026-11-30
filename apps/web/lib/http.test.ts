import { createServer, type IncomingMessage, type Server, type ServerResponse } from "node:http";
import type { AddressInfo } from "node:net";
import { afterAll, beforeAll, describe, expect, it } from "vitest";
import { ApiError, serviceFetch } from "./http";

type Handler = (req: IncomingMessage, body: string, res: ServerResponse) => void;

let server: Server;
let handler: Handler = (_req, _body, res) => res.end();
let baseUrl: string;

beforeAll(async () => {
  server = createServer((req, res) => {
    let body = "";
    req.on("data", (chunk: Buffer) => (body += chunk.toString()));
    req.on("end", () => handler(req, body, res));
  });
  await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", resolve));
  baseUrl = `http://127.0.0.1:${(server.address() as AddressInfo).port}`;
});

afterAll(() => new Promise<void>((resolve) => server.close(() => resolve())));

describe("serviceFetch", () => {
  it("returns the JSON body and the ETag", async () => {
    handler = (_req, _body, res) =>
      res.writeHead(200, { "content-type": "application/json", etag: '"3"' }).end('{"id":"p1"}');

    const result = await serviceFetch<{ id: string }>("catalog", "/seller/products/p1", { baseUrl });

    expect(result).toEqual({ data: { id: "p1" }, etag: '"3"' });
  });

  it("sends the bearer key, extra headers and a JSON body", async () => {
    let seen: Record<string, string | undefined> = {};
    handler = (req, body, res) => {
      seen = {
        auth: req.headers.authorization,
        ifMatch: req.headers["if-match"] as string,
        type: req.headers["content-type"],
        method: req.method,
        body,
      };
      res.writeHead(200, { "content-type": "application/json" }).end("{}");
    };

    await serviceFetch("catalog", "/seller/products/p1", {
      method: "PUT",
      bearer: "bk_test_key",
      headers: { "If-Match": '"3"' },
      body: { title: "Leiteira" },
      baseUrl,
    });

    expect(seen).toEqual({
      auth: "Bearer bk_test_key",
      ifMatch: '"3"',
      type: "application/json",
      method: "PUT",
      body: '{"title":"Leiteira"}',
    });
  });

  it("turns a problem response into an ApiError with the slug and detail", async () => {
    handler = (_req, _body, res) =>
      res
        .writeHead(409, { "content-type": "application/problem+json" })
        .end('{"type":"https://balaio.dev/problems/out-of-stock","detail":"only 2 left"}');

    const error = await serviceFetch("orders", "/carts/c1/checkout", { method: "POST", body: {}, baseUrl }).catch(
      (e: unknown) => e,
    );

    expect(error).toBeInstanceOf(ApiError);
    expect(error).toMatchObject({ status: 409, type: "out-of-stock", detail: "only 2 left" });
  });

  it("reports a response that is not a problem as unknown", async () => {
    handler = (_req, _body, res) => res.writeHead(502, { "content-type": "text/html" }).end("<html>");

    await expect(serviceFetch("orders", "/carts/c1", { baseUrl })).rejects.toMatchObject({
      status: 502,
      type: "unknown",
    });
  });

  it("reports a service it cannot reach as unavailable", async () => {
    await expect(serviceFetch("orders", "/carts/c1", { baseUrl: "http://127.0.0.1:1" })).rejects.toMatchObject({
      status: 0,
      type: "unavailable",
    });
  });
});
