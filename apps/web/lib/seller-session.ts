import { cookies } from "next/headers";
import { redirect } from "next/navigation";

/**
 * The seller session is the seller's API key in an httpOnly cookie scoped to /seller: only server
 * code reads it and calls the catalog with it (ADR 0006). Cookies can only change in server
 * actions and route handlers, so a page that finds the key invalid goes through /seller/session/end.
 */
export const SELLER_COOKIE = "balaio_seller";
export const SELLER_COOKIE_PATH = "/seller";
const MAX_AGE_SECONDS = 8 * 60 * 60;

/** Why the sign-in page was opened, with the message it shows. */
export const SIGN_IN_REASONS = {
  "invalid-key": "Your API key is no longer valid. Sign in with an active key.",
  "signed-out": "You are signed out.",
} as const;

export type SignInReason = keyof typeof SIGN_IN_REASONS;

export function isSignInReason(value: unknown): value is SignInReason {
  return typeof value === "string" && Object.hasOwn(SIGN_IN_REASONS, value);
}

export async function readSellerKey(): Promise<string | null> {
  return (await cookies()).get(SELLER_COOKIE)?.value ?? null;
}

export async function requireSellerKey(): Promise<string> {
  const key = await readSellerKey();
  if (!key) redirect("/seller/login");
  return key;
}

export async function startSellerSession(apiKey: string): Promise<void> {
  (await cookies()).set(SELLER_COOKIE, apiKey, {
    httpOnly: true,
    sameSite: "strict",
    path: SELLER_COOKIE_PATH,
    secure: process.env.WEB_COOKIE_SECURE === "true",
    maxAge: MAX_AGE_SECONDS,
  });
}

export async function endSellerSession(): Promise<void> {
  (await cookies()).delete({ name: SELLER_COOKIE, path: SELLER_COOKIE_PATH });
}
