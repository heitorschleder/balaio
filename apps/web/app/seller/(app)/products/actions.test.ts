import { beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "@/lib/http";

const sellerApi = vi.fn();
vi.mock("@/lib/seller-api", () => ({ sellerApi: (...args: unknown[]) => sellerApi(...args) }));
vi.mock("next/cache", () => ({ revalidatePath: () => undefined }));
vi.mock("next/navigation", () => ({
  redirect: (url: string) => {
    throw new Error(`REDIRECT ${url}`);
  },
}));

const { createProduct, updateProduct } = await import("./actions");

const fields = { title: "Leiteira de inox 1 L", description: "", categorySlug: "cozinha", price: "74,90", status: "ACTIVE" };

function form(extra: Record<string, string>): FormData {
  const data = new FormData();
  for (const [name, value] of Object.entries({ ...fields, ...extra })) data.set(name, value);
  return data;
}

const ID = "00000000-0000-4000-b200-0000000000a1";
const IDLE = { status: "idle" as const, message: "", errors: {}, values: {} };

beforeEach(() => {
  sellerApi.mockReset();
});

describe("updateProduct", () => {
  it("sends the version the seller read as If-Match", async () => {
    sellerApi.mockResolvedValue({ data: { id: "p1", version: 4, sku: "CA-1", ...fields, priceMinor: 7490 }, etag: '"4"' });

    const result = await updateProduct(ID, IDLE, form({ version: "3" }));

    expect(sellerApi).toHaveBeenCalledWith(`/seller/products/${ID}`, {
      method: "PUT",
      headers: { "If-Match": '"3"' },
      body: expect.objectContaining({ priceMinor: 7490, status: "ACTIVE" }),
    });
    expect(result).toMatchObject({ status: "saved", version: 4 });
  });

  it("reports a concurrent edit without overwriting it", async () => {
    sellerApi.mockRejectedValue(new ApiError(412, "version-mismatch", "the product changed since you read it; its current version is 5"));

    const result = await updateProduct(ID, IDLE, form({ version: "3" }));

    expect(result.status).toBe("conflict");
    expect(result.message).toMatch(/changed since you opened it/);
    expect(result.values.title).toBe("Leiteira de inox 1 L");
  });
});

describe("createProduct", () => {
  it("puts a duplicate SKU on the SKU field", async () => {
    sellerApi.mockRejectedValue(new ApiError(409, "duplicate-sku", "SKU CA-1 is already used by your product p9"));

    const result = await createProduct(IDLE, form({ sku: "CA-1" }));

    expect(result).toMatchObject({ status: "error", errors: { sku: "You already have a product with this SKU." } });
  });

  it("opens the new product after creating it", async () => {
    sellerApi.mockResolvedValue({ data: { id: "p2", version: 1 }, etag: '"1"' });

    await expect(createProduct(IDLE, form({ sku: "CA-2" }))).rejects.toThrow("REDIRECT /seller/products/p2?created=1");
  });
});
