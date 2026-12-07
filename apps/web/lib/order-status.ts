import type { IconComponent, Tone } from "@heitorschleder/trama";
import { Ban, CircleCheck, Clock, Hourglass, Undo2 } from "lucide-react";
import type { OrderStatus } from "./types";

/** How an order's status reads, for the buyer's order page and the seller's order list. */
export const ORDER_STATUS: Record<OrderStatus, { label: string; tone: Tone; icon: IconComponent }> = {
  AWAITING_PAYMENT: { label: "Awaiting payment", tone: "warning", icon: Clock },
  PAYMENT_PENDING: { label: "Payment pending", tone: "info", icon: Hourglass },
  CONFIRMED: { label: "Confirmed", tone: "success", icon: CircleCheck },
  CANCELLED: { label: "Cancelled", tone: "neutral", icon: Ban },
  REFUNDED: { label: "Refunded", tone: "neutral", icon: Undo2 },
};

export const ORDER_STATUSES = Object.keys(ORDER_STATUS) as OrderStatus[];
