import { describe, expect, it } from "vitest";
import { checkoutFieldsFor } from "./checkout-defaults";
import type { BuyerProfile } from "./types";

const ADDRESS = {
  recipient: "Ana Souza",
  street: "Rua das Flores",
  number: "120",
  complement: "Apto 3",
  district: "Centro",
  city: "Curitiba",
  state: "PR",
  postalCode: "80010000",
};

function profile(checkoutDefaults: BuyerProfile["checkoutDefaults"]): BuyerProfile {
  return { id: "b1", name: "Ana Souza", email: "ana@example.com", checkoutDefaults };
}

describe("checkoutFieldsFor", () => {
  it("fills name and email for a buyer with no orders", () => {
    expect(checkoutFieldsFor(profile(null))).toEqual({ name: "Ana Souza", email: "ana@example.com" });
  });

  it("adds the CPF and address of the newest order, formatted as typed", () => {
    expect(checkoutFieldsFor(profile({ taxId: "52998224725", shippingAddress: ADDRESS }))).toEqual({
      name: "Ana Souza",
      email: "ana@example.com",
      taxId: "529.982.247-25",
      postalCode: "80010-000",
      street: "Rua das Flores",
      number: "120",
      complement: "Apto 3",
      district: "Centro",
      city: "Curitiba",
      state: "PR",
    });
  });

  it("leaves out what the newest order did not have", () => {
    const fields = checkoutFieldsFor(profile({ shippingAddress: { ...ADDRESS, complement: undefined } }));
    expect(fields.taxId).toBeUndefined();
    expect(fields.complement).toBeUndefined();
    expect(fields.city).toBe("Curitiba");
  });

  it("gives nothing for a guest", () => {
    expect(checkoutFieldsFor(null)).toEqual({});
  });
});
