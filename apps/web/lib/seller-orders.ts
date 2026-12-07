import { serviceFetch } from "./http";
import { idSegment } from "./ids";
import type { OrderShipment, ShipmentStatus } from "./types";

/** The seller's own package among an order's shipments (one per seller), or null before shipping creates it. */
export function shipmentFor(list: OrderShipment[], sellerId: string): OrderShipment | null {
  return list.find((shipment) => shipment.sellerId === sellerId) ?? null;
}

/** The seller's package as the order list shows it. */
export interface SellerShipment {
  status: ShipmentStatus;
  /** The order was refunded after the package left the seller. */
  returnToSeller: boolean;
}

/**
 * The state of the seller's package for each order, from shipping's per-order list (ADR 0015). Null as a
 * whole when shipping fails in any way (down, an error, a body that is not JSON): the order list still
 * renders and says shipment state is unavailable.
 */
export async function loadShipmentStates(
  orderIds: string[],
  sellerId: string,
  { baseUrl }: { baseUrl?: string } = {},
): Promise<Map<string, SellerShipment | null> | null> {
  try {
    const entries = await Promise.all(
      orderIds.map(async (id) => {
        const { data } = await serviceFetch<OrderShipment[]>("shipping", `/orders/${idSegment(id)}/shipments`, { baseUrl });
        const own = shipmentFor(data, sellerId);
        return [id, own ? { status: own.status, returnToSeller: own.returnToSeller === true } : null] as const;
      }),
    );
    return new Map(entries);
  } catch (error) {
    console.error("shipment state unavailable:", error instanceof Error ? error.message : error);
    return null;
  }
}
