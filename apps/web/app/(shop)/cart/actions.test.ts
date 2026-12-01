import { describe, expect, it, vi } from "vitest";

const forgetCart = vi.fn();
vi.mock("@/lib/cart-cookie", () => ({
  currentCart: async () => ({ kind: "open", cart: { id: "c1", status: "OPEN", items: [], subtotalMinor: 0, currency: "BRL" } }),
  forgetCart: () => forgetCart(),
  rememberCart: async () => undefined,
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
});
