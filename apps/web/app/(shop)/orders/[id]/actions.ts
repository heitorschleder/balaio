"use server";

import { revalidatePath } from "next/cache";
import { formText } from "@/lib/action-result";
import { ApiError } from "@/lib/http";
import * as orders from "@/lib/orders";
import { nextKeyAfter, parseCardForm, type CardField } from "@/lib/payment";
import { problemMessage } from "@/lib/problems";

/** No answer from orders or from Vintém: the payment may still go through. */
const NO_ANSWER = new Set(["unavailable", "payment-unavailable"]);
const NO_ANSWER_MESSAGE =
  "The payment did not get an answer in time and may still go through. This page shows the result when it arrives; you will not be charged twice.";

export interface PayState {
  status: "idle" | "error" | "declined" | "submitted";
  message: string;
  /** The Idempotency-Key the next submit sends. */
  key: string;
  fieldErrors: Partial<Record<CardField, string>>;
  /** Refilled after an answer (React resets the form); the card number and code never are. */
  kept: { expiry: string; holderName: string };
}

/**
 * Pays the order by card or Pix. Card data goes to the orders service (and on to Vintém) and is
 * never logged or stored here. After any answer the order page re-renders with the new status.
 */
export async function pay(orderId: string, previous: PayState, form: FormData): Promise<PayState> {
  const key = previous.key;
  const kept = { expiry: formText(form, "expiry"), holderName: formText(form, "holderName") };
  const method = formText(form, "method");
  let body: orders.PaymentBody;
  if (method === "PIX") {
    body = { method: "PIX" };
  } else if (method === "CARD") {
    const parsed = parseCardForm(form);
    if (!parsed.ok) return { status: "error", message: "Check the card details.", key, fieldErrors: parsed.errors, kept };
    body = { method: "CARD", card: parsed.card };
  } else {
    return { status: "error", message: "Choose card or Pix.", key, fieldErrors: {}, kept };
  }

  try {
    await orders.pay(orderId, key, body);
    revalidatePath(`/orders/${orderId}`);
    return { status: "submitted", message: "", key, fieldErrors: {}, kept };
  } catch (error) {
    if (!(error instanceof ApiError)) throw error;
    revalidatePath(`/orders/${orderId}`);
    // A decline puts the order back to AWAITING_PAYMENT with its reason, which the page shows.
    const status = error.type === "payment-declined" ? "declined" : "error";
    const message = NO_ANSWER.has(error.type) ? NO_ANSWER_MESSAGE : problemMessage(error);
    return { status, message, key: nextKeyAfter(error, key), fieldErrors: {}, kept };
  }
}

export async function cancelOrder(orderId: string): Promise<{ error: string | null }> {
  try {
    await orders.cancelOrder(orderId);
  } catch (error) {
    if (!(error instanceof ApiError)) throw error;
    return { error: problemMessage(error) };
  }
  revalidatePath(`/orders/${orderId}`);
  return { error: null };
}
