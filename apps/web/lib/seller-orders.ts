import { ApiError, serviceFetch } from "./http";
import { idSegment } from "./ids";
import type { OrderShipment, ShipmentStatus } from "./types";

/** The seller's own package among an order's shipments (one per seller), or null before shipping creates it. */
export function shipmentFor(list: OrderShipment[], sellerId: string): OrderShipment | null {
  return list.find((shipment) => shipment.sellerId === sellerId) ?? null;
}

/**
 * The state of the seller's package for each order, from shipping's per-order list (ADR 0015). Null as a
 * whole when shipping fails: the order list still renders and says shipment state is unavailable.
 */
export async function loadShipmentStates(
  orderIds: string[],
  sellerId: string,
  { baseUrl }: { baseUrl?: string } = {},
): Promise<Map<string, ShipmentStatus | null> | null> {
  try {
    const entries = await Promise.all(
      orderIds.map(async (id) => {
        const { data } = await serviceFetch<OrderShipment[]>("shipping", `/orders/${idSegment(id)}/shipments`, { baseUrl });
        return [id, shipmentFor(data, sellerId)?.status ?? null] as const;
      }),
    );
    return new Map(entries);
  } catch (error) {
    if (error instanceof ApiError) return null;
    throw error;
  }
}
