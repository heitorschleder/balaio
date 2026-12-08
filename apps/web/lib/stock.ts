import type { StockMovement } from "./types";

export type AdjustmentField = "direction" | "quantity" | "reason";

export const MAX_UNITS = 100_000;
export const MAX_REASON = 200;

export type ParsedAdjustment =
  | { ok: true; body: { delta: number; reason: string } }
  | { ok: false; errors: Partial<Record<AdjustmentField, string>> };

/** Reads the adjust-stock form: units received or written off, and why. */
export function parseAdjustment(form: FormData): ParsedAdjustment {
  const direction = String(form.get("direction") ?? "");
  const quantity = String(form.get("quantity") ?? "").trim();
  const reason = String(form.get("reason") ?? "").trim();
  const errors: Partial<Record<AdjustmentField, string>> = {};

  if (direction !== "receive" && direction !== "write-off") errors.direction = "Choose Receive or Write off.";
  const units = /^\d+$/.test(quantity) ? Number(quantity) : NaN;
  if (!Number.isInteger(units) || units < 1 || units > MAX_UNITS) {
    errors.quantity = `Enter a whole number of units from 1 to ${MAX_UNITS.toLocaleString("en-US")}.`;
  }
  if (!reason) errors.reason = "Say why, for example “Delivery from supplier” or “Damaged in transit”.";
  else if (reason.length > MAX_REASON) errors.reason = `Keep the reason under ${MAX_REASON} characters.`;

  if (Object.keys(errors).length > 0) return { ok: false, errors };
  return { ok: true, body: { delta: direction === "receive" ? units : -units, reason } };
}

const KIND_LABELS: Record<Exclude<StockMovement["kind"], "ADJUSTED">, string> = {
  SET: "Stock set",
  RESERVED: "Reserved by an order",
  RELEASED: "Released, order not paid",
  SOLD: "Sold",
  RETURNED: "Back in stock after a refund",
};

const ACTORS: Record<NonNullable<StockMovement["actor"]>, string> = {
  SELLER: "by you",
  OPERATOR: "by a Balaio operator",
};

/** How the stock history names a ledger line, and the reason and author when someone changed it by hand. */
export function movementText(movement: StockMovement): { label: string; detail: string | null } {
  const label =
    movement.kind === "ADJUSTED" ? (movement.delta > 0 ? "Received" : "Written off") : KIND_LABELS[movement.kind];
  if (!movement.actor) return { label, detail: null };
  const parts = [movement.reason, ACTORS[movement.actor]].filter(Boolean);
  return { label, detail: parts.join(" · ") };
}

/** A fresh Idempotency-Key for the next adjustment; a retry of the same submit reuses it. */
export function newAdjustmentKey(): string {
  return `stock-${crypto.randomUUID()}`;
}

export function units(count: number): string {
  return `${count} ${count === 1 ? "unit" : "units"}`;
}
