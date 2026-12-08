import type { OrderStatus } from "./types";

/** The shopper's way through a purchase, as the cart and order pages show it. */
export const CHECKOUT_STEPS = [
  { key: "cart", label: "Cart" },
  { key: "address", label: "Address" },
  { key: "payment", label: "Payment" },
  { key: "delivery", label: "Delivery" },
] as const;

export type CheckoutStepKey = (typeof CHECKOUT_STEPS)[number]["key"];
export type StepState = "done" | "current" | "upcoming";

/**
 * Where the shopper is. The cart page holds the cart and the address form (null: no order yet);
 * an order waits for payment until it is confirmed, then it is about delivery. A cancelled or refunded order is
 * closed and has no step.
 */
export function checkoutStep(status: OrderStatus | null): CheckoutStepKey | "closed" {
  switch (status) {
    case null:
      return "address";
    case "AWAITING_PAYMENT":
    case "PAYMENT_PENDING":
      return "payment";
    case "CONFIRMED":
      return "delivery";
    case "CANCELLED":
    case "REFUNDED":
      return "closed";
  }
}

/** The state of each step in CHECKOUT_STEPS order. */
export function stepStates(current: CheckoutStepKey): StepState[] {
  const at = CHECKOUT_STEPS.findIndex((step) => step.key === current);
  return CHECKOUT_STEPS.map((_, index) => (index < at ? "done" : index === at ? "current" : "upcoming"));
}
