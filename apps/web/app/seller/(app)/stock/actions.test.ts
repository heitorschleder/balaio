import { beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "@/lib/http";

const sellerApi = vi.fn();
const revalidatePath = vi.fn();
vi.mock("@/lib/seller-api", () => ({ sellerApi: (...args: unknown[]) => sellerApi(...args) }));
vi.mock("next/cache", () => ({ revalidatePath: (path: string) => revalidatePath(path) }));

const { adjustStock } = await import("./actions");

const ID = "00000000-0000-4000-b200-0000000000a1";
const IDLE = { status: "idle" as const, message: "", key: "stock-first", errors: {}, values: {} };

function form(values: Record<string, string>): FormData {
  const data = new FormData();
  for (const [name, value] of Object.entries(values)) data.set(name, value);
  return data;
}

beforeEach(() => {
  sellerApi.mockReset();
  revalidatePath.mockReset();
});

describe("adjustStock", () => {
  it("sends the adjustment with the form's key, then hands out a new key", async () => {
    sellerApi.mockResolvedValue({ data: { available: 15 } });

    const result = await adjustStock(ID, IDLE, form({ direction: "receive", quantity: "5", reason: "Delivery" }));

    expect(sellerApi).toHaveBeenCalledWith(`/seller/stock/${ID}/adjustments`, {
      service: "orders",
      method: "POST",
      headers: { "Idempotency-Key": "stock-first" },
      body: { delta: 5, reason: "Delivery" },
    });
    expect(result.status).toBe("done");
    expect(result.message).toBe("Received 5 units. 15 available now.");
    expect(result.key).not.toBe("stock-first");
    expect(result.values).toEqual({});
    expect(revalidatePath).toHaveBeenCalledWith(`/seller/stock/${ID}`);
    expect(revalidatePath).toHaveBeenCalledWith("/seller/stock");
  });

  it("says one unit, not one units", async () => {
    sellerApi.mockResolvedValue({ data: { available: 0 } });
    const result = await adjustStock(ID, IDLE, form({ direction: "write-off", quantity: "1", reason: "Broken" }));
    expect(result.message).toBe("Wrote off 1 unit. 0 available now.");
  });

  it("keeps the key and what was typed when the write-off is refused", async () => {
    sellerApi.mockRejectedValue(
      new ApiError(409, "insufficient-stock", "only 2 units are available; reserved units cannot be written off"),
    );

    const result = await adjustStock(ID, IDLE, form({ direction: "write-off", quantity: "20", reason: "Damaged" }));

    expect(result.status).toBe("error");
    expect(result.message).toBe("Only 2 units are available. Units held by unpaid orders cannot be written off.");
    expect(result.key).toBe("stock-first");
    expect(result.values).toEqual({ direction: "write-off", quantity: "20", reason: "Damaged" });
  });

  it("after a lost answer and an edited resubmit, says the first change may be saved and frees the form", async () => {
    sellerApi.mockRejectedValue(new ApiError(409, "idempotency-conflict", "key reused with a different request"));

    const result = await adjustStock(ID, IDLE, form({ direction: "receive", quantity: "6", reason: "Delivery" }));

    expect(result.status).toBe("error");
    expect(result.message).toBe("Your previous change may already be saved. Check the history before trying again.");
    expect(result.key).not.toBe("stock-first");
    expect(revalidatePath).toHaveBeenCalledWith(`/seller/stock/${ID}`);
  });

  it("never calls the API with an invalid form", async () => {
    const result = await adjustStock(ID, IDLE, form({ direction: "receive", quantity: "0", reason: "" }));

    expect(sellerApi).not.toHaveBeenCalled();
    expect(result.status).toBe("error");
    expect(result.errors.quantity).toBeDefined();
    expect(result.errors.reason).toBeDefined();
  });
});
