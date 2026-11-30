import { beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "@/lib/http";

const pay = vi.fn();
vi.mock("@/lib/orders", () => ({ pay: (...args: unknown[]) => pay(...args) }));
vi.mock("next/cache", () => ({ revalidatePath: () => undefined }));

const actions = await import("./actions");

const IDLE = { status: "idle" as const, message: "", key: "web-1", fieldErrors: {}, kept: { expiry: "", holderName: "" } };

function cardForm(): FormData {
  const data = new FormData();
  for (const [k, v] of Object.entries({ method: "CARD", number: "4111111111111111", expiry: "12/30", cvc: "123", holderName: "Ana" })) {
    data.set(k, v);
  }
  return data;
}

beforeEach(() => {
  pay.mockReset();
});

describe("pay", () => {
  it("keeps the key and says the payment may still go through when orders does not answer", async () => {
    pay.mockRejectedValue(new ApiError(0, "unavailable", "timeout"));

    const result = await actions.pay("o1", IDLE, cardForm());

    expect(pay).toHaveBeenCalledWith("o1", "web-1", expect.objectContaining({ method: "CARD" }));
    expect(result.key).toBe("web-1");
    expect(result.message).toMatch(/not be charged twice/);
  });

  it("gives a new key after a decline", async () => {
    pay.mockRejectedValue(new ApiError(402, "payment-declined", "do_not_honor"));

    const result = await actions.pay("o1", IDLE, cardForm());

    expect(result.status).toBe("declined");
    expect(result.key).not.toBe("web-1");
  });
});
