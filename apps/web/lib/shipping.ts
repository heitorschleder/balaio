import { ApiError, serviceFetch } from "./http";
import { idSegment } from "./ids";
import { isTrackingCode } from "./tracking";
import type { OrderShipment, TrackingView } from "./types";

/** Calls to the shipping service. The order id and the tracking codes are the buyer's capability (ADR 0009). */

export type OrderTracking = { ok: true; shipments: TrackingView[] } | { ok: false };

/**
 * The order's packages as the buyer may see them. Empty while the order's confirmation is still on
 * its way to shipping. Shipping being down is not an error for the order page, so it is reported, not thrown.
 */
export async function loadTracking(orderId: string, { baseUrl }: { baseUrl?: string } = {}): Promise<OrderTracking> {
  try {
    const { data: list } = await serviceFetch<OrderShipment[]>("shipping", `/orders/${idSegment(orderId)}/shipments`, {
      baseUrl,
    });
    const shipments = await Promise.all(
      list.filter((s) => isTrackingCode(s.trackingCode)).map((s) => getTracking(s.trackingCode, { baseUrl })),
    );
    return { ok: true, shipments };
  } catch (error) {
    if (error instanceof ApiError) return { ok: false };
    throw error;
  }
}

/**
 * One package by its tracking code; check the code with `isTrackingCode` first. Only the buyer's
 * fields are kept, so whatever shipping adds later never reaches the browser through this app.
 */
export async function getTracking(code: string, { baseUrl }: { baseUrl?: string } = {}): Promise<TrackingView> {
  const v = (await serviceFetch<TrackingView>("shipping", `/tracking/${code}`, { baseUrl })).data;
  const p = v.currentPosition;
  return {
    trackingCode: v.trackingCode,
    status: v.status,
    sellerName: v.sellerName,
    destination: { city: v.destination.city, state: v.destination.state },
    items: v.items.map(({ title, quantity }) => ({ title, quantity })),
    timeline: v.timeline.map(({ status, note, at }) => (note == null ? { status, at } : { status, note, at })),
    ...(v.returnToSeller === true && { returnToSeller: true }),
    ...(p && {
      currentPosition: {
        lat: p.lat,
        lng: p.lng,
        ...(p.accuracyM != null && { accuracyM: p.accuracyM }),
        recordedAt: p.recordedAt,
      },
    }),
    updatedAt: v.updatedAt,
  };
}
