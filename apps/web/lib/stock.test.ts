import { describe, expect, it } from "vitest";
import { movementText, newAdjustmentKey, parseAdjustment } from "./stock";
import type { StockMovement } from "./types";

function form(values: Record<string, string>): FormData {
  const data = new FormData();
  for (const [name, value] of Object.entries(values)) data.set(name, value);
  return data;
}

describe("parseAdjustment", () => {
  it("turns received units into a positive delta", () => {
    expect(parseAdjustment(form({ direction: "receive", quantity: "5", reason: " Delivery from roaster " }))).toEqual({
      ok: true,
      body: { delta: 5, reason: "Delivery from roaster" },
    });
  });

  it("turns written-off units into a negative delta", () => {
    expect(parseAdjustment(form({ direction: "write-off", quantity: "2", reason: "Damaged" }))).toEqual({
      ok: true,
      body: { delta: -2, reason: "Damaged" },
    });
  });

  it.each(["0", "1.5", "-3", "100001", "", "abc", "1e3"])("refuses the quantity %j", (quantity) => {
    const result = parseAdjustment(form({ direction: "receive", quantity, reason: "x" }));
    expect(result).toMatchObject({ ok: false, errors: { quantity: expect.any(String) } });
  });

  it("accepts 100 000 units", () => {
    expect(parseAdjustment(form({ direction: "receive", quantity: "100000", reason: "x" }))).toMatchObject({ ok: true });
  });

  it("needs a direction and a reason of at most 200 characters", () => {
    const result = parseAdjustment(form({ quantity: "1", reason: "   " }));
    expect(result).toMatchObject({ ok: false, errors: { direction: expect.any(String), reason: expect.any(String) } });
    const long = parseAdjustment(form({ direction: "receive", quantity: "1", reason: "a".repeat(201) }));
    expect(long).toMatchObject({ ok: false, errors: { reason: expect.any(String) } });
  });
});

describe("movementText", () => {
  const base: StockMovement = { id: 1, kind: "ADJUSTED", delta: 5, availableAfter: 5, createdAt: "2026-12-08T10:00:00Z" };

  it("names hand adjustments by direction and by who made them", () => {
    expect(movementText({ ...base, reason: "Delivery", actor: "SELLER" })).toEqual({ label: "Received", detail: "Delivery · by you" });
    expect(movementText({ ...base, delta: -2, reason: "Damaged", actor: "OPERATOR" })).toEqual({
      label: "Written off",
      detail: "Damaged · by a Balaio operator",
    });
    expect(movementText({ ...base, kind: "SET", actor: "OPERATOR" })).toEqual({ label: "Stock set", detail: "by a Balaio operator" });
  });

  it("names the movements orders make", () => {
    expect(movementText({ ...base, kind: "RESERVED", delta: -1 }).label).toBe("Reserved by an order");
    expect(movementText({ ...base, kind: "RELEASED" }).label).toBe("Released, order not paid");
    expect(movementText({ ...base, kind: "SOLD", delta: 0 }).label).toBe("Sold");
    expect(movementText({ ...base, kind: "RETURNED", reason: "refund: package cancelled before pickup" })).toEqual({
      label: "Back in stock after a refund",
      detail: null,
    });
    expect(movementText({ ...base, kind: "RESERVED" }).detail).toBeNull();
  });
});

it("mints a fresh key each time", () => {
  expect(newAdjustmentKey()).toMatch(/^stock-[0-9a-f-]{36}$/);
  expect(newAdjustmentKey()).not.toBe(newAdjustmentKey());
});
