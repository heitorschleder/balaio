import { beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "@/lib/http";

const startSellerSession = vi.fn();
vi.mock("@/lib/seller-session", () => ({ startSellerSession: (key: string) => startSellerSession(key) }));
vi.mock("next/navigation", () => ({
  redirect: (url: string) => {
    throw new Error(`REDIRECT ${url}`);
  },
}));
const serviceFetch = vi.fn();
vi.mock("@/lib/http", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/lib/http")>()),
  serviceFetch: (...args: unknown[]) => serviceFetch(...args),
}));

const { signIn } = await import("./actions");

const VALID = "bk_test_SampleCasaAromaSandbox0000000001";

function form(key: string): FormData {
  const data = new FormData();
  data.set("apiKey", key);
  return data;
}

beforeEach(() => {
  startSellerSession.mockReset();
  serviceFetch.mockReset();
});

describe("seller signIn", () => {
  it("rejects a malformed key without calling the catalog", async () => {
    await expect(signIn({ error: null }, form("vk_test_123"))).resolves.toEqual({
      error: "Seller API keys start with bk_test_ followed by 32 letters and digits.",
    });
    expect(serviceFetch).not.toHaveBeenCalled();
  });

  it("rejects a key the catalog does not accept", async () => {
    serviceFetch.mockRejectedValue(new ApiError(401, "unauthenticated", ""));

    await expect(signIn({ error: null }, form(VALID))).resolves.toEqual({ error: "This API key is not valid." });
    expect(startSellerSession).not.toHaveBeenCalled();
  });

  it("explains when the catalog is down", async () => {
    serviceFetch.mockRejectedValue(new ApiError(0, "unavailable", "ECONNREFUSED"));

    expect((await signIn({ error: null }, form(VALID))).error).toMatch(/cannot be reached/);
  });

  it("starts the session with a trimmed valid key and opens the products", async () => {
    serviceFetch.mockResolvedValue({ data: { id: "s1", slug: "casa-aroma", name: "Casa Aroma (sample)" }, etag: null });

    await expect(signIn({ error: null }, form(`  ${VALID} `))).rejects.toThrow("REDIRECT /seller/products");
    expect(serviceFetch).toHaveBeenCalledWith("catalog", "/seller/me", { bearer: VALID });
    expect(startSellerSession).toHaveBeenCalledWith(VALID);
  });
});
