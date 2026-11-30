import { describe, expect, it } from "vitest";
import { ApiError } from "./http";
import { newPaymentKey, nextKeyAfter, parseCardForm } from "./payment";

function form(fields: Record<string, string>): FormData {
  const data = new FormData();
  for (const [name, value] of Object.entries(fields)) data.set(name, value);
  return data;
}

describe("payment keys", () => {
  it("mints a key per form", () => {
    const key = newPaymentKey();
    expect(key).toMatch(/^web-[0-9a-f-]{36}$/);
    expect(newPaymentKey()).not.toBe(key);
  });

  it("gives a new key after a decline, so the next card is a new payment", () => {
    for (const type of ["payment-declined", "payment-closed", "payment-rejected", "idempotency-conflict"]) {
      expect(nextKeyAfter(new ApiError(402, type, ""), "web-1")).not.toBe("web-1");
    }
  });

  it("keeps the key after an outage or a lost answer, so resending cannot charge twice", () => {
    for (const type of ["payment-unavailable", "unavailable", "payment-in-progress", "unknown"]) {
      expect(nextKeyAfter(new ApiError(503, type, ""), "web-1")).toBe("web-1");
    }
  });
});

describe("parseCardForm", () => {
  const valid = { number: "4111 1111 1111 1111", expiry: "12/30", cvc: "123", holderName: " Ana Lima " };

  it("reads the card with digits only and a four-digit year", () => {
    expect(parseCardForm(form(valid))).toEqual({
      ok: true,
      card: { number: "4111111111111111", expMonth: 12, expYear: 2030, cvc: "123", holderName: "Ana Lima" },
    });
  });

  it("accepts a two-digit month without a leading zero and MM/YYYY", () => {
    expect(parseCardForm(form({ ...valid, expiry: "3/2031" }))).toMatchObject({ card: { expMonth: 3, expYear: 2031 } });
  });

  it("names every field that is wrong", () => {
    const result = parseCardForm(form({ number: "4111", expiry: "13/30", cvc: "12345", holderName: "" }));
    expect(result.ok).toBe(false);
    if (!result.ok) expect(Object.keys(result.errors).sort()).toEqual(["cvc", "expiry", "holderName", "number"]);
  });
});
