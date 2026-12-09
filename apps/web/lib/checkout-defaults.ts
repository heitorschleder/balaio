import type { CheckoutField } from "@/app/(shop)/cart/actions";
import { ADDRESS_FIELDS, formatCep } from "./address";
import type { BuyerProfile } from "./types";

function formatCpf(digits: string): string {
  return /^\d{11}$/.test(digits) ? `${digits.slice(0, 3)}.${digits.slice(3, 6)}.${digits.slice(6, 9)}-${digits.slice(9)}` : digits;
}

/** The checkout form's starting values for a signed-in buyer: name, email, and the CPF and address of their newest order. */
export function checkoutFieldsFor(buyer: BuyerProfile | null): Partial<Record<CheckoutField, string>> {
  if (!buyer) return {};
  const fields: Partial<Record<CheckoutField, string>> = { name: buyer.name, email: buyer.email };
  const defaults = buyer.checkoutDefaults;
  if (defaults?.taxId) fields.taxId = formatCpf(defaults.taxId);
  const address = defaults?.shippingAddress;
  if (address) {
    for (const name of ADDRESS_FIELDS) {
      const value = address[name];
      if (value) fields[name] = name === "postalCode" ? formatCep(value) : value;
    }
  }
  return fields;
}
