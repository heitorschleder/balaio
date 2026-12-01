import { afterEach, describe, expect, it, vi } from "vitest";
import { GET } from "./route";

const call = (path: string[]) => GET(new Request("http://web/media/x"), { params: Promise.resolve({ path }) });

describe("GET /media/[...path]", () => {
  afterEach(() => vi.restoreAllMocks());

  it("refuses a path that is not an image under /media without calling the catalog", async () => {
    const fetchSpy = vi.spyOn(globalThis, "fetch");
    expect((await call(["..", "seller", "products"])).status).toBe(404);
    expect((await call(["sample", "x.html"])).status).toBe(404);
    expect(fetchSpy).not.toHaveBeenCalled();
  });

  it("streams the catalog's image with its content type and a cache header", async () => {
    const fetchSpy = vi
      .spyOn(globalThis, "fetch")
      .mockResolvedValue(new Response("<svg/>", { status: 200, headers: { "Content-Type": "image/svg+xml" } }));
    const response = await call(["sample", "ca-caf-001-1.svg"]);
    expect(String(fetchSpy.mock.calls[0]![0])).toMatch(/\/media\/sample\/ca-caf-001-1\.svg$/);
    expect(response.status).toBe(200);
    expect(response.headers.get("Content-Type")).toBe("image/svg+xml");
    expect(response.headers.get("Cache-Control")).toBe("public, max-age=86400");
    expect(await response.text()).toBe("<svg/>");
  });

  it("releases the catalog's response body when it is an error", async () => {
    const upstream = new Response("not here", { status: 404 });
    const cancel = vi.spyOn(upstream.body!, "cancel");
    vi.spyOn(globalThis, "fetch").mockResolvedValueOnce(upstream);
    expect((await call(["sample", "gone.svg"])).status).toBe(404);
    expect(cancel).toHaveBeenCalled();
  });

  it("passes a missing image on as 404 and an outage as 502", async () => {
    vi.spyOn(globalThis, "fetch").mockResolvedValueOnce(new Response("", { status: 404 }));
    expect((await call(["sample", "gone.svg"])).status).toBe(404);
    vi.spyOn(globalThis, "fetch").mockRejectedValueOnce(new TypeError("fetch failed"));
    expect((await call(["sample", "x.svg"])).status).toBe(502);
  });
});
