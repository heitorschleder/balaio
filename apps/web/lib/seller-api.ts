import { cache } from "react";
import { redirect } from "next/navigation";
import { ApiError, serviceFetch, type FetchOptions, type FetchResult } from "./http";
import { problemMessage } from "./problems";
import { endSellerSession, requireSellerKey } from "./seller-session";
import type { SellerProductSummary, SellerView } from "./types";

/**
 * Calls a seller API (the catalog's by default, or the orders service's) as the signed-in seller. A
 * rejected key ends the session.
 */
export async function sellerApi<T>(
  path: string,
  { service = "catalog", ...options }: Omit<FetchOptions, "bearer"> & { service?: "catalog" | "orders" } = {},
): Promise<FetchResult<T>> {
  const key = await requireSellerKey();
  try {
    return await serviceFetch<T>(service, path, { ...options, bearer: key });
  } catch (error) {
    if (error instanceof ApiError && error.status === 401) await signOutRejectedKey();
    throw error;
  }
}

/**
 * Server actions can delete the cookie and redirect straight to sign-in. A page that is rendering
 * cannot change cookies (Next.js throws), so it goes through the /seller/session/end route handler.
 */
async function signOutRejectedKey(): Promise<never> {
  let cookieDeleted = true;
  try {
    await endSellerSession();
  } catch {
    cookieDeleted = false;
  }
  redirect(cookieDeleted ? "/seller/login?reason=invalid-key" : "/seller/session/end?reason=invalid-key");
}

/** The signed-in seller, fetched once per request. */
export const getSeller = cache(async () => (await sellerApi<SellerView>("/seller/me")).data);

/**
 * The seller for the dashboard layout. An error thrown by a layout skips its own segment's error
 * boundary, so an outage comes back as a message for the layout to show. A rejected key still
 * signs out (sellerApi redirects).
 */
export async function loadSeller(): Promise<{ ok: true; seller: SellerView } | { ok: false; message: string }> {
  try {
    return { ok: true, seller: await getSeller() };
  } catch (error) {
    if (error instanceof ApiError) return { ok: false, message: problemMessage(error) };
    throw error;
  }
}

/**
 * The seller's product counts for the dashboard's summary row, or null when the catalog fails: the
 * row says so and the product list below still renders. A rejected key still signs out.
 */
export async function loadSellerSummary(): Promise<SellerProductSummary | null> {
  try {
    return (await sellerApi<SellerProductSummary>("/seller/products/summary")).data;
  } catch (error) {
    if (!(error instanceof ApiError)) throw error;
    console.error("seller summary unavailable:", error.message);
    return null;
  }
}
