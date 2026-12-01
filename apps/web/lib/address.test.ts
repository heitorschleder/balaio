import { describe, expect, it } from "vitest";
import { formatCep, parseAddress } from "./address";

function form(fields: Record<string, string>): FormData {
  const data = new FormData();
  for (const [name, value] of Object.entries(fields)) data.set(name, value);
  return data;
}

const valid = {
  postalCode: " 80010-000 ",
  street: " Rua XV de Novembro ",
  number: "123",
  complement: "",
  district: "Centro",
  city: "Curitiba",
  state: "pr",
};

describe("parseAddress", () => {
  it("builds the orders service's shippingAddress, trimmed, without an empty complement", () => {
    expect(parseAddress(form(valid))).toEqual({
      ok: true,
      address: {
        postalCode: "80010-000",
        street: "Rua XV de Novembro",
        number: "123",
        district: "Centro",
        city: "Curitiba",
        state: "PR",
      },
    });
  });

  it("keeps a complement", () => {
    const parsed = parseAddress(form({ ...valid, complement: " apto 12 " }));
    expect(parsed.ok && parsed.address.complement).toBe("apto 12");
  });

  it("refuses a CEP that is not 8 digits", () => {
    expect(parseAddress(form({ ...valid, postalCode: "8001-000" }))).toEqual({
      ok: false,
      error: "Enter the CEP as 8 digits, such as 80010-000.",
    });
  });

  it("refuses a state that is not one of the 27", () => {
    expect(parseAddress(form({ ...valid, state: "XX" }))).toEqual({ ok: false, error: "Choose the state." });
  });

  it("names the first missing field", () => {
    expect(parseAddress(form({ ...valid, street: " " }))).toEqual({ ok: false, error: "Enter the street (up to 160 characters)." });
    expect(parseAddress(form({ ...valid, number: "" }))).toEqual({ ok: false, error: "Enter the number (up to 20 characters)." });
    expect(parseAddress(form({ ...valid, district: "" }))).toEqual({ ok: false, error: "Enter the district (up to 80 characters)." });
    expect(parseAddress(form({ ...valid, city: "" }))).toEqual({ ok: false, error: "Enter the city (up to 80 characters)." });
  });

  it("names the fields in the order the form shows them", () => {
    expect(parseAddress(form({ ...valid, state: "", street: "" }))).toEqual({ ok: false, error: "Choose the state." });
    expect(parseAddress(form({ ...valid, street: "", city: "" }))).toEqual({ ok: false, error: "Enter the city (up to 80 characters)." });
  });

  it("refuses a complement over 80 characters", () => {
    expect(parseAddress(form({ ...valid, complement: "x".repeat(81) }))).toEqual({
      ok: false,
      error: "Use at most 80 characters in the complement.",
    });
  });
});

describe("formatCep", () => {
  it("shows the stored 8 digits with the hyphen", () => {
    expect(formatCep("80010000")).toBe("80010-000");
    expect(formatCep("80010-000")).toBe("80010-000");
  });
});
