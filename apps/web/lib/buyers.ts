import { serviceFetch } from "./http";
import type { BuyerOrderSummary, BuyerProfile, BuyerSession } from "./types";

/** Calls to the orders service's buyer accounts (ADR 0019). Only server code calls them. */

export async function signUp(input: { name: string; email: string; password: string }): Promise<BuyerSession> {
  return (await serviceFetch<BuyerSession>("orders", "/buyers", { method: "POST", body: input })).data;
}

export async function signIn(input: { email: string; password: string }): Promise<BuyerSession> {
  return (await serviceFetch<BuyerSession>("orders", "/buyers/sessions", { method: "POST", body: input })).data;
}

export async function signOut(token: string): Promise<void> {
  await serviceFetch<void>("orders", "/buyers/sessions/current", { method: "DELETE", bearer: token });
}

export async function getMe(token: string): Promise<BuyerProfile> {
  return (await serviceFetch<BuyerProfile>("orders", "/buyers/me", { bearer: token })).data;
}

export async function myOrders(token: string, limit = 50): Promise<BuyerOrderSummary[]> {
  return (await serviceFetch<BuyerOrderSummary[]>("orders", `/buyers/me/orders?limit=${limit}`, { bearer: token })).data;
}
