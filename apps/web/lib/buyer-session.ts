import { cookies } from "next/headers";
import { getMe } from "./buyers";
import { ApiError } from "./http";
import type { BuyerProfile, BuyerSession } from "./types";

/**
 * The buyer session (ADR 0019): the orders service's session token and its support pass, each in an
 * httpOnly cookie for the whole site. Only server code reads them. The support pass is written into
 * shop pages for Prosa's widget when the widget is on; the session token never leaves the server.
 */
export const BUYER_COOKIE = "balaio_buyer";
export const SUPPORT_PASS_COOKIE = "balaio_support_pass";

export async function readBuyerToken(): Promise<string | null> {
  return (await cookies()).get(BUYER_COOKIE)?.value ?? null;
}

export async function readSupportPass(): Promise<string | null> {
  return (await cookies()).get(SUPPORT_PASS_COOKIE)?.value ?? null;
}

/** Only server actions and route handlers may call this (Next.js rule for cookie writes). */
export async function startBuyerSession(session: BuyerSession): Promise<void> {
  const jar = await cookies();
  const options = {
    httpOnly: true,
    sameSite: "lax" as const,
    path: "/",
    secure: process.env.WEB_COOKIE_SECURE === "true",
    expires: new Date(session.expiresAt),
  };
  jar.set(BUYER_COOKIE, session.token, options);
  jar.set(SUPPORT_PASS_COOKIE, session.supportPass, options);
}

export async function endBuyerSession(): Promise<void> {
  const jar = await cookies();
  jar.delete({ name: BUYER_COOKIE, path: "/" });
  jar.delete({ name: SUPPORT_PASS_COOKIE, path: "/" });
}

export type BuyerState =
  | { kind: "guest" }
  | { kind: "signed-in"; token: string; buyer: BuyerProfile }
  /** A cookie is there but the orders service could not say whose it is (down or erroring). */
  | { kind: "unknown"; token: string };

/** Who is shopping. A session the orders service no longer accepts counts as a guest. */
export async function currentBuyer(): Promise<BuyerState> {
  const token = await readBuyerToken();
  if (!token) return { kind: "guest" };
  try {
    return { kind: "signed-in", token, buyer: await getMe(token) };
  } catch (error) {
    if (error instanceof ApiError && error.status === 401) return { kind: "guest" };
    if (error instanceof ApiError) return { kind: "unknown", token };
    throw error;
  }
}
