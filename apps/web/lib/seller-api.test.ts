import { describe, expect, it, vi } from "vitest";
import { ApiError } from "./http";

vi.mock("./seller-session", () => ({ requireSellerKey: async () => "bk_test_key", endSellerSession: async () => undefined }));
vi.mock("next/navigation", () => ({
  redirect: (url: string) => {
    throw new Error(`REDIRECT ${url}`);
  },
}));
const serviceFetch = vi.fn();
vi.mock("./http", async (importOriginal) => ({
  ...(await importOriginal<typeof import("./http")>()),
  serviceFetch: (...args: unknown[]) => serviceFetch(...args),
}));

const { loadSeller } = await import("./seller-api");

describe("loadSeller", () => {
  it("returns the seller", async () => {
    serviceFetch.mockResolvedValue({ data: { id: "s1", slug: "casa", name: "Casa", activeProducts: 1 }, etag: null });
    expect(await loadSeller()).toEqual({ ok: true, seller: { id: "s1", slug: "casa", name: "Casa", activeProducts: 1 } });
  });

  it("reports an outage instead of throwing, so the dashboard can say what is wrong", async () => {
    serviceFetch.mockRejectedValue(new ApiError(0, "unavailable", "ECONNREFUSED"));
    expect(await loadSeller()).toEqual({ ok: false, message: expect.stringMatching(/cannot be reached/) });
  });

  it("still signs out a rejected key", async () => {
    serviceFetch.mockRejectedValue(new ApiError(401, "unauthenticated", ""));
    await expect(loadSeller()).rejects.toThrow("REDIRECT /seller/login?reason=invalid-key");
  });
});
