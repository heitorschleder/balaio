import { describe, expect, it, vi } from "vitest";
import { MAX_QUANTITY, quantityAfterAdding, resolveCart } from "./cart";
import { ApiError } from "./http";
import type { CartView } from "./types";

const open: CartView = { id: "c1", status: "OPEN", items: [], subtotalMinor: 0, currency: "BRL" };

describe("resolveCart", () => {
  it("has no cart without a cookie, and does not call the service", async () => {
    const fetchCart = vi.fn();
    expect(await resolveCart(null, fetchCart)).toEqual({ kind: "none" });
    expect(fetchCart).not.toHaveBeenCalled();
  });

  it("returns an open cart", async () => {
    expect(await resolveCart("c1", async () => open)).toEqual({ kind: "open", cart: open });
  });

  it("points a checked-out cart at its order", async () => {
    const done = { ...open, status: "CHECKED_OUT", orderId: "o1" };
    expect(await resolveCart("c1", async () => done)).toEqual({ kind: "checked-out", orderId: "o1" });
  });

  it("treats a cart the service does not know as gone", async () => {
    const missing = async () => {
      throw new ApiError(404, "not-found", "cart c1 does not exist");
    };
    expect(await resolveCart("c1", missing)).toEqual({ kind: "gone" });
  });

  it("treats a cookie that is not a cart id as gone", async () => {
    const invalid = async () => {
      throw new ApiError(422, "validation", "id has an invalid value");
    };
    expect(await resolveCart("not-a-uuid", invalid)).toEqual({ kind: "gone" });
  });

  it("lets other errors through", async () => {
    const down = async () => {
      throw new ApiError(0, "unavailable", "ECONNREFUSED");
    };
    await expect(resolveCart("c1", down)).rejects.toMatchObject({ type: "unavailable" });
  });
});

describe("quantityAfterAdding", () => {
  it("adds to what is already in the cart", () => {
    expect(quantityAfterAdding(2, 3)).toBe(5);
  });

  it("stops at the most one order can hold", () => {
    expect(quantityAfterAdding(8, 5)).toBe(MAX_QUANTITY);
  });

  it("reports nothing to add when the line is full", () => {
    expect(quantityAfterAdding(MAX_QUANTITY, 1)).toBeNull();
  });
});
