import { describe, expect, it, vi } from "vitest";

const forgetCart = vi.fn();
vi.mock("@/lib/cart-cookie", () => ({
  currentCart: async () => ({ kind: "open", cart: { id: "c1", status: "OPEN", items: [], subtotalMinor: 0, currency: "BRL" } }),
  forgetCart: () => forgetCart(),
  rememberCart: async () => undefined,
}));
vi.mock("@/lib/orders", () => ({ checkout: async () => ({ id: "o1" }) }));
vi.mock("next/cache", () => ({ revalidatePath: () => undefined }));
vi.mock("next/navigation", () => ({
  redirect: (url: string) => {
    throw new Error(`REDIRECT ${url}`);
  },
}));

const { checkout } = await import("./actions");

describe("checkout", () => {
  it("opens the order and keeps the cart cookie, so the cart page links back to an unpaid order", async () => {
    const form = new FormData();
    form.set("name", "Ana Lima");
    form.set("email", "ana@example.com");

    await expect(checkout({ error: null, fields: { name: "", email: "" } }, form)).rejects.toThrow("REDIRECT /orders/o1");
    expect(forgetCart).not.toHaveBeenCalled();
  });
});
