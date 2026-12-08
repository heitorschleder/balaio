import { describe, expect, it } from "vitest";
import { ORDER_STATUS, ORDER_STATUSES } from "./order-status";

describe("ORDER_STATUS", () => {
  it("has a refunded status, listed last so the seller's filters keep their order", () => {
    expect(ORDER_STATUS.REFUNDED.label).toBe("Refunded");
    expect(ORDER_STATUSES.at(-1)).toBe("REFUNDED");
  });
});
