import type { ApiError } from "./http";

/** What a shopper or a seller reads for each problem the services can return to this app. */
const MESSAGES: Record<string, string> = {
  "search-unavailable": "Search is temporarily unavailable. Product pages still work.",
  "catalog-unavailable": "The catalog cannot be reached right now, so prices cannot be checked. Try again in a moment.",
  "unknown-product": "This product does not exist.",
  "product-unavailable": "A product in your cart is no longer for sale. Remove it, then check out.",
  "out-of-stock": "There is not enough stock for an item in your cart. Lower the quantity or remove it.",
  "cart-empty": "Your cart is empty. Add a product before checking out.",
  "cart-full": "Your cart has too many different products. Remove one to add another.",
  "cart-checked-out": "This cart was already checked out.",
  "payment-declined": "The card was declined. Pay with another card.",
  "payment-in-progress": "A payment for this order is being processed. Wait a few seconds and reload the page.",
  "payment-rejected": "The payments service rejected this payment. Check the card details and try again.",
  "payment-closed": "The last payment ended without paying the order. Pay again.",
  "order-confirmed": "This order is already paid.",
  "order-cancelled": "This order was cancelled.",
  "order-expired": "This order was not paid in time and its items were released.",
  "idempotency-conflict": "This form was already used for a different payment. Reload the page and try again.",
  "duplicate-sku": "You already have a product with this SKU.",
  "unknown-category": "Choose one of the listed categories.",
  "unsupported-currency": "The marketplace sells in BRL only.",
  "version-mismatch":
    "This product changed since you opened it. Reload to see the current values, then reapply your change.",
  "not-found": "This item does not exist.",
  "invalid-credentials": "Email or password is wrong.",
  "email-taken": "An account with this email already exists. Sign in instead.",
  unauthenticated: "Your sign-in ended. Sign in again.",
  unavailable: "The service cannot be reached. Check that it is running, then try again.",
};

export function problemMessage(error: ApiError): string {
  if (error.type === "validation" && error.detail) return error.detail;
  return MESSAGES[error.type] ?? `The service returned an error (status ${error.status}).`;
}
