import type { ShippingAddress } from "./types";

// Reads the checkout's delivery address. Limits mirror the orders service's ShippingAddressRequest.

export const ADDRESS_FIELDS = ["postalCode", "street", "number", "complement", "district", "city", "state"] as const;

/** The 27 federative units, in the order a shopper scans them: alphabetical by code. */
export const STATES = [
  "AC", "AL", "AM", "AP", "BA", "CE", "DF", "ES", "GO", "MA", "MG", "MS", "MT", "PA",
  "PB", "PE", "PI", "PR", "RJ", "RN", "RO", "RR", "RS", "SC", "SE", "SP", "TO",
];

const CEP = /^\d{5}-?\d{3}$/;

export type ParsedAddress = { ok: true; address: ShippingAddress } | { ok: false; error: string };

// Not formText from action-result: that module imports the server's HTTP client, and the checkout
// form (a client component) imports STATES from here.
function text(form: FormData, name: string): string {
  const value = form.get(name);
  return typeof value === "string" ? value.trim() : "";
}

export function parseAddress(form: FormData): ParsedAddress {
  const postalCode = text(form, "postalCode");
  if (!CEP.test(postalCode)) return { ok: false, error: "Enter the CEP as 8 digits, such as 80010-000." };

  const state = text(form, "state").toUpperCase();
  if (!STATES.includes(state)) return { ok: false, error: "Choose the state." };

  const required = (name: string, max: number): string | { error: string } => {
    const value = text(form, name);
    return value && value.length <= max ? value : { error: `Enter the ${name} (up to ${max} characters).` };
  };
  // In the order the form shows them, so the message names the first one the shopper sees.
  const city = required("city", 80);
  if (typeof city !== "string") return { ok: false, ...city };
  const district = required("district", 80);
  if (typeof district !== "string") return { ok: false, ...district };
  const street = required("street", 160);
  if (typeof street !== "string") return { ok: false, ...street };
  const number = required("number", 20);
  if (typeof number !== "string") return { ok: false, ...number };

  const complement = text(form, "complement");
  if (complement.length > 80) return { ok: false, error: "Use at most 80 characters in the complement." };

  return {
    ok: true,
    address: {
      postalCode,
      street,
      number,
      ...(complement ? { complement } : {}),
      district,
      city,
      state,
    },
  };
}

/** The orders service stores the CEP as 8 digits; people read it as 80010-000. */
export function formatCep(postalCode: string): string {
  const digits = postalCode.replace(/\D/g, "");
  return digits.length === 8 ? `${digits.slice(0, 5)}-${digits.slice(5)}` : postalCode;
}
