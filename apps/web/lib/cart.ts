import { ApiError } from "./http";
import type { CartView } from "./types";

/** The most units of one product a cart takes (CartService.MAX_QUANTITY in the orders service). */
export const MAX_QUANTITY = 10;

export type CartState =
  | { kind: "none" }
  | { kind: "gone" }
  | { kind: "open"; cart: CartView }
  | { kind: "checked-out"; orderId: string };

/**
 * What the cart cookie points at. A cart the orders service does not know (deleted database, a
 * hand-edited cookie) is "gone", and the caller starts a new one.
 */
export async function resolveCart(cartId: string | null, fetchCart: (id: string) => Promise<CartView>): Promise<CartState> {
  if (!cartId) return { kind: "none" };
  try {
    const cart = await fetchCart(cartId);
    if (cart.status !== "OPEN" && cart.orderId) return { kind: "checked-out", orderId: cart.orderId };
    return { kind: "open", cart };
  } catch (error) {
    if (error instanceof ApiError && (error.status === 404 || error.status === 422)) return { kind: "gone" };
    throw error;
  }
}

/** The new quantity when a shopper adds `added` units, or null when the line is already full. */
export function quantityAfterAdding(current: number, added: number): number | null {
  if (current >= MAX_QUANTITY) return null;
  return Math.min(current + added, MAX_QUANTITY);
}
