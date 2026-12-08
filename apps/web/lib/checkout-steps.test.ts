import { describe, expect, it } from "vitest";
import { CHECKOUT_STEPS, checkoutStep, stepStates } from "./checkout-steps";

describe("checkoutStep", () => {
  it("is the address step on the cart page", () => {
    expect(checkoutStep(null)).toBe("address");
  });

  it("follows the order's status", () => {
    expect(checkoutStep("AWAITING_PAYMENT")).toBe("payment");
    expect(checkoutStep("PAYMENT_PENDING")).toBe("payment");
    expect(checkoutStep("CONFIRMED")).toBe("delivery");
    expect(checkoutStep("CANCELLED")).toBe("closed");
    expect(checkoutStep("REFUNDED")).toBe("closed");
  });
});

describe("stepStates", () => {
  it("marks earlier steps done and later ones upcoming", () => {
    expect(CHECKOUT_STEPS.map((step) => step.key)).toEqual(["cart", "address", "payment", "delivery"]);
    expect(stepStates("payment")).toEqual(["done", "done", "current", "upcoming"]);
    expect(stepStates("address")).toEqual(["done", "current", "upcoming", "upcoming"]);
    expect(stepStates("delivery")).toEqual(["done", "done", "done", "current"]);
  });
});
