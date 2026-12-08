import { serviceFetch } from "./http";
import { idSegment } from "./ids";
import type { CartView, OrderView, ShippingAddress } from "./types";

/** Calls to the orders service. Cart and order ids are unguessable UUIDs; holding one is the access. */

const path = idSegment;

export async function createCart(): Promise<CartView> {
  return (await serviceFetch<CartView>("orders", "/carts", { method: "POST" })).data;
}

export async function getCart(id: string): Promise<CartView> {
  return (await serviceFetch<CartView>("orders", `/carts/${path(id)}`)).data;
}

export async function setItem(cartId: string, productId: string, quantity: number): Promise<CartView> {
  return (
    await serviceFetch<CartView>("orders", `/carts/${path(cartId)}/items/${path(productId)}`, {
      method: "PUT",
      body: { quantity },
    })
  ).data;
}

export async function removeItem(cartId: string, productId: string): Promise<CartView> {
  return (await serviceFetch<CartView>("orders", `/carts/${path(cartId)}/items/${path(productId)}`, { method: "DELETE" }))
    .data;
}

/**
 * Repeating a checkout returns the order the cart already became. `taxId` is the buyer's CPF, for the invoice.
 * With `buyerToken` the order belongs to that signed-in buyer and takes their account's email (ADR 0019).
 */
export async function checkout(
  cartId: string,
  buyer: { name: string; email: string; taxId?: string },
  shippingAddress: ShippingAddress,
  buyerToken?: string,
): Promise<OrderView> {
  return (
    await serviceFetch<OrderView>("orders", `/carts/${path(cartId)}/checkout`, {
      method: "POST",
      body: { buyer, shippingAddress },
      bearer: buyerToken,
    })
  ).data;
}

export async function getOrder(id: string): Promise<OrderView> {
  return (await serviceFetch<OrderView>("orders", `/orders/${path(id)}`)).data;
}

export type PaymentBody =
  | { method: "PIX" }
  | { method: "CARD"; card: { number: string; expMonth: number; expYear: number; cvc: string; holderName: string } };

/** 200 paid, 202 pending; a decline or any other problem throws an ApiError. */
export async function pay(orderId: string, idempotencyKey: string, body: PaymentBody): Promise<OrderView> {
  return (
    await serviceFetch<OrderView>("orders", `/orders/${path(orderId)}/payments`, {
      method: "POST",
      headers: { "Idempotency-Key": idempotencyKey },
      body,
    })
  ).data;
}

export async function cancelOrder(orderId: string): Promise<OrderView> {
  return (await serviceFetch<OrderView>("orders", `/orders/${path(orderId)}/cancel`, { method: "POST" })).data;
}
