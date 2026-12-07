import type { ShipmentStatus, TrackingPosition, TrackingView } from "./types";

/**
 * Live tracking state, framework-free so it can be tested without a browser. The shipping socket
 * (ADR 0009) sends `snapshot` and `status` messages with the whole view, and `position` messages with
 * the newest GPS point. A push can arrive just before the snapshot, so the newest one wins.
 */

/** How often the page reads the package when the socket cannot be opened. */
export const POLL_INTERVAL_MS = 10_000;
/** Failed connections in a row before the page starts polling as well. */
const POLL_AFTER_FAILURES = 3;
const MAX_DELAY_MS = 30_000;
/** Shipping closes with this code when the tracking code is unknown. */
const UNKNOWN_CODE = 4404;

const CODE = /^BL[2-9A-HJ-NP-Z]{10}$/;

export function isTrackingCode(code: string): boolean {
  return CODE.test(code);
}

export function isFinished(status: ShipmentStatus): boolean {
  return status === "DELIVERED" || status === "DELIVERY_FAILED" || status === "CANCELLED";
}

/** `http://host:8422` → `ws://host:8422/ws/tracking/<code>`; a path in the base (`https://host/shipping`) is kept. */
export function trackingSocketUrl(publicBase: string, code: string): string {
  const base = new URL(publicBase);
  if (!base.pathname.endsWith("/")) base.pathname += "/";
  const url = new URL(`ws/tracking/${encodeURIComponent(code)}`, base);
  url.protocol = url.protocol === "https:" ? "wss:" : "ws:";
  return url.toString();
}

const time = (iso: string) => Date.parse(iso);

function isView(value: unknown): value is TrackingView {
  if (typeof value !== "object" || value === null) return false;
  const v = value as Partial<TrackingView>;
  return (
    typeof v.trackingCode === "string" &&
    typeof v.status === "string" &&
    typeof v.updatedAt === "string" &&
    !Number.isNaN(time(v.updatedAt)) &&
    Array.isArray(v.timeline)
  );
}

function isPosition(value: unknown): value is TrackingPosition {
  if (typeof value !== "object" || value === null) return false;
  const p = value as Partial<TrackingPosition>;
  return (
    typeof p.lat === "number" &&
    typeof p.lng === "number" &&
    typeof p.recordedAt === "string" &&
    !Number.isNaN(time(p.recordedAt))
  );
}

/** The newer of two views of the same package; used for socket messages and for polled reads. */
export function mergeView(current: TrackingView, incoming: TrackingView): TrackingView {
  if (incoming.trackingCode !== current.trackingCode) return current;
  if (time(incoming.updatedAt) < time(current.updatedAt)) return current;
  // A recorded point does not move updatedAt, so a late read can carry an older point: keep the newer one.
  const kept = current.currentPosition;
  const read = incoming.currentPosition;
  if (incoming.status === "PICKED_UP" && kept && (!read || time(read.recordedAt) < time(kept.recordedAt))) {
    return { ...incoming, currentPosition: kept };
  }
  return incoming;
}

/** Applies one socket message; anything unreadable, older or about another package leaves `current` as it is. */
export function applyMessage(current: TrackingView, raw: string): TrackingView {
  let message: unknown;
  try {
    message = JSON.parse(raw);
  } catch {
    return current;
  }
  if (typeof message !== "object" || message === null) return current;
  const { type, shipment, position } = message as { type?: unknown; shipment?: unknown; position?: unknown };

  if ((type === "snapshot" || type === "status") && isView(shipment)) return mergeView(current, shipment);
  if (type === "position" && isPosition(position)) {
    if (current.status !== "PICKED_UP") return current;
    const last = current.currentPosition;
    if (last && time(position.recordedAt) <= time(last.recordedAt)) return current;
    return { ...current, currentPosition: position };
  }
  return current;
}

/** A socket open this long before it closed was working; the next failure counts from one again. */
const STABLE_MS = 10_000;

/**
 * Failed connections in a row after a close. A socket that delivers its snapshot and drops at once
 * (a proxy's idle timeout, a slow client dropped by shipping) still counts, so the backoff keeps growing.
 */
export function failuresAfterClose({ previous, received, openMs }: { previous: number; received: boolean; openMs: number }): number {
  return received && openMs >= STABLE_MS ? 1 : previous + 1;
}

export type Step = { kind: "stop" } | { kind: "retry"; delayMs: number; poll: boolean };

/**
 * What to do after the socket closed. `failures` comes from `failuresAfterClose`.
 * A finished package or an unknown code ends tracking; anything else reconnects with backoff, and
 * from the third failure the page also polls so it stays current behind a proxy that drops sockets.
 */
export function nextStep({ code, failures, finished }: { code: number; failures: number; finished: boolean }): Step {
  if (finished || code === UNKNOWN_CODE) return { kind: "stop" };
  const attempt = Math.max(failures, 1);
  return {
    kind: "retry",
    delayMs: Math.min(1000 * 2 ** (attempt - 1), MAX_DELAY_MS),
    poll: attempt >= POLL_AFTER_FAILURES,
  };
}

export const STATUS_LABELS: Record<ShipmentStatus, string> = {
  READY_FOR_PICKUP: "Ready for pickup",
  ASSIGNED: "Courier assigned",
  PICKED_UP: "On its way",
  DELIVERED: "Delivered",
  DELIVERY_FAILED: "Delivery failed",
  CANCELLED: "Cancelled",
};

/** Timeline notes: why a delivery failed, or what a refund did to the package (ADR 0017). */
const NOTES: Record<string, string> = {
  ORDER_REFUNDED: "the order was refunded",
  RETURN_TO_SELLER: "the order was refunded, so the package goes back to the seller",
  RECIPIENT_ABSENT: "nobody was there to receive it",
  ADDRESS_NOT_FOUND: "the courier could not find the address",
  REFUSED: "the package was refused at the door",
  DAMAGED: "the package was damaged",
};

/** One timeline line in the buyer's words. Notes are failure reasons and refund outcomes. */
export function describeEvent(event: { status: ShipmentStatus; note?: string }): string {
  const label = STATUS_LABELS[event.status] ?? event.status;
  if (!event.note) return label;
  return `${label}: ${NOTES[event.note] ?? event.note.toLowerCase().replaceAll("_", " ")}`;
}
