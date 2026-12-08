import { describe, expect, it, vi } from "vitest";

const forgetCart = vi.fn();
vi.mock("@/lib/cart-cookie", () => ({
  currentCart: async () => ({ kind: "open", cart: { id: "c1", status: "OPEN", items: [], subtotalMinor: 0, currency: "BRL" } }),
  forgetCart: () => forgetCart(),
  rememberCart: async () => undefined,
}));
let buyerToken: string | null = null;
const endBuyerSession = vi.fn(async () => undefined);
vi.mock("@/lib/buyer-session", () => ({
  readBuyerToken: async () => buyerToken,
  endBuyerSession: () => endBuyerSession(),
}));
const ordersCheckout = vi.fn<(...args: unknown[]) => Promise<{ id: string }>>(async () => ({ id: "o1" }));
vi.mock("@/lib/orders", () => ({ checkout: (...args: unknown[]) => ordersCheckout(...args) }));
vi.mock("next/cache", () => ({ revalidatePath: () => undefined }));
vi.mock("next/navigation", () => ({
  redirect: (url: string) => {
    throw new Error(`REDIRECT ${url}`);
  },
}));

const { checkout } = await import("./actions");

const EMPTY = { error: null, fields: {} };

function filled(overrides: Record<string, string> = {}): FormData {
  const form = new FormData();
  const fields = {
    name: "Ana Lima",
    email: "ana@example.com",
    taxId: "529.982.247-25",
    postalCode: "80010-000",
    street: "Rua XV de Novembro",
    number: "123",
    complement: "",
    district: "Centro",
    city: "Curitiba",
    state: "PR",
    ...overrides,
  };
  for (const [name, value] of Object.entries(fields)) form.set(name, value);
  return form;
}

describe("checkout", () => {
  it("opens the order and keeps the cart cookie, so the cart page links back to an unpaid order", async () => {
    await expect(checkout(EMPTY, filled())).rejects.toThrow("REDIRECT /orders/o1");
    expect(forgetCart).not.toHaveBeenCalled();
  });

  it("sends the buyer, with the CPF as digits, and the delivery address to the orders service", async () => {
    ordersCheckout.mockClear();
    await expect(checkout(EMPTY, filled({ complement: "apto 12" }))).rejects.toThrow("REDIRECT");
    expect(ordersCheckout).toHaveBeenCalledWith(
      "c1",
      { name: "Ana Lima", email: "ana@example.com", taxId: "52998224725" },
      {
        postalCode: "80010-000",
        street: "Rua XV de Novembro",
        number: "123",
        complement: "apto 12",
        district: "Centro",
        city: "Curitiba",
        state: "PR",
      },
      undefined,
    );
  });

  it("refuses a bad address without calling the service, and gives every field back", async () => {
    ordersCheckout.mockClear();
    const state = await checkout(EMPTY, filled({ postalCode: "123" }));
    expect(state.error).toBe("Enter the CEP as 8 digits, such as 80010-000.");
    expect(state.fields).toMatchObject({ name: "Ana Lima", postalCode: "123", city: "Curitiba", state: "PR" });
    expect(ordersCheckout).not.toHaveBeenCalled();
  });

  it("refuses a CPF whose check digits do not match without calling the service", async () => {
    ordersCheckout.mockClear();
    const state = await checkout(EMPTY, filled({ taxId: "529.982.247-26" }));
    expect(state.error).toBe("Check the CPF: it has 11 digits and they must match.");
    expect(state.fields).toMatchObject({ name: "Ana Lima", taxId: "529.982.247-26" });
    expect(ordersCheckout).not.toHaveBeenCalled();
  });

  it("refuses a missing CPF", async () => {
    ordersCheckout.mockClear();
    const state = await checkout(EMPTY, filled({ taxId: "" }));
    expect(state.error).toBe("Check the CPF: it has 11 digits and they must match.");
    expect(ordersCheckout).not.toHaveBeenCalled();
  });

  it("checks out as the signed-in buyer when there is a buyer session", async () => {
    ordersCheckout.mockClear();
    buyerToken = "bs_token";
    try {
      await expect(checkout(EMPTY, filled())).rejects.toThrow("REDIRECT /orders/o1");
      expect(ordersCheckout.mock.calls[0]?.[3]).toBe("bs_token");
    } finally {
      buyerToken = null;
    }
  });

  it("does not place a guest order when the buyer's session ended: it signs out and says so", async () => {
    const { ApiError } = await import("@/lib/http");
    ordersCheckout.mockClear();
    ordersCheckout.mockRejectedValueOnce(new ApiError(401, "unauthenticated", "sign in again"));
    endBuyerSession.mockClear();
    buyerToken = "bs_ended";
    try {
      const result = await checkout(EMPTY, filled());
      expect(result.error).toBe("Your sign-in ended, so the order was not placed. Sign in again, or place it as a guest.");
      expect(result.fields.email).toBe("ana@example.com");
      expect(endBuyerSession).toHaveBeenCalledOnce();
      expect(ordersCheckout).toHaveBeenCalledOnce();
    } finally {
      buyerToken = null;
    }
  });
});
