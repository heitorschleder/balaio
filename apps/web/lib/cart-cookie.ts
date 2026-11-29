import { cookies } from "next/headers";
import { resolveCart, type CartState } from "./cart";
import { getCart } from "./orders";

/** The shopper's cart id, in an httpOnly cookie: there are no shopper accounts (ADR 0006). */
export const CART_COOKIE = "balaio_cart";
const MAX_AGE_SECONDS = 30 * 24 * 60 * 60;

export async function readCartId(): Promise<string | null> {
  return (await cookies()).get(CART_COOKIE)?.value ?? null;
}

/** Only server actions and route handlers may call this (Next.js rule for cookie writes). */
export async function rememberCart(id: string): Promise<void> {
  (await cookies()).set(CART_COOKIE, id, {
    httpOnly: true,
    sameSite: "lax",
    path: "/",
    secure: process.env.WEB_COOKIE_SECURE === "true",
    maxAge: MAX_AGE_SECONDS,
  });
}

export async function forgetCart(): Promise<void> {
  (await cookies()).delete(CART_COOKIE);
}

export async function currentCart(): Promise<CartState> {
  return resolveCart(await readCartId(), getCart);
}
