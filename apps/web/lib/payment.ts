import type { ApiError } from "./http";

/**
 * Payment form helpers. The Idempotency-Key is minted on the server when the order page renders and
 * kept in the form's action state, so a double click or a resend sends the same key and the orders
 * service charges at most once. A decline ends that payment, so the form gets a fresh key for the
 * next card. When no answer comes back, orders has already marked the order PAYMENT_PENDING and
 * refuses another payment until its reconciler settles the first one.
 */

export function newPaymentKey(): string {
  return `web-${crypto.randomUUID()}`;
}

/** Problems after which the same key can never succeed: the next try is a new payment. */
const KEY_SPENT = new Set(["payment-declined", "payment-closed", "payment-rejected", "idempotency-conflict"]);

export function nextKeyAfter(error: ApiError, key: string): string {
  return KEY_SPENT.has(error.type) ? newPaymentKey() : key;
}

export interface Card {
  number: string;
  expMonth: number;
  expYear: number;
  cvc: string;
  holderName: string;
}

export type CardField = "number" | "expiry" | "cvc" | "holderName";

export type ParsedCard = { ok: true; card: Card } | { ok: false; errors: Partial<Record<CardField, string>> };

function text(form: FormData, name: string): string {
  const value = form.get(name);
  return typeof value === "string" ? value.trim() : "";
}

/** Reads the card fields as a person types them: spaces in the number, expiry as MM/YY or MM/YYYY. */
export function parseCardForm(form: FormData): ParsedCard {
  const errors: Partial<Record<CardField, string>> = {};

  const number = text(form, "number").replace(/[\s-]/g, "");
  if (!/^\d{12,19}$/.test(number)) errors.number = "Enter the card number (12 to 19 digits).";

  const expiry = /^(\d{1,2})\s*\/\s*(\d{2}|\d{4})$/.exec(text(form, "expiry"));
  const expMonth = expiry ? Number(expiry[1]) : 0;
  const year = expiry ? Number(expiry[2]) : 0;
  const expYear = year < 100 ? 2000 + year : year;
  if (!expiry || expMonth < 1 || expMonth > 12) errors.expiry = "Enter the expiry as MM/YY.";

  const cvc = text(form, "cvc");
  if (!/^\d{3,4}$/.test(cvc)) errors.cvc = "Enter the 3 or 4 digit security code.";

  const holderName = text(form, "holderName");
  if (!holderName || holderName.length > 100) errors.holderName = "Enter the name printed on the card.";

  if (Object.keys(errors).length > 0) return { ok: false, errors };
  return { ok: true, card: { number, expMonth, expYear, cvc, holderName } };
}
