import { describe, expect, it } from "vitest";
import { parseProductForm } from "./product-form";

function form(fields: Record<string, string>): FormData {
  const data = new FormData();
  for (const [name, value] of Object.entries(fields)) data.set(name, value);
  return data;
}

const valid = {
  sku: "CA-COZ-010",
  title: " Leiteira de inox 1 L ",
  description: "Inox 18/8.",
  categorySlug: "cozinha",
  price: "74,90",
  status: "DRAFT",
};

describe("parseProductForm", () => {
  it("builds a create body with the SKU and the price in centavos", () => {
    expect(parseProductForm(form(valid), "create")).toEqual({
      ok: true,
      body: {
        sku: "CA-COZ-010",
        title: "Leiteira de inox 1 L",
        description: "Inox 18/8.",
        categorySlug: "cozinha",
        priceMinor: 7490,
        currency: "BRL",
        status: "DRAFT",
      },
    });
  });

  it("leaves the SKU out of an update, since it cannot change", () => {
    const result = parseProductForm(form({ ...valid, price: "1.234,50", status: "ACTIVE" }), "update");
    expect(result).toMatchObject({ ok: true, body: { priceMinor: 123450, status: "ACTIVE" } });
    expect(result.ok && "sku" in result.body).toBe(false);
  });

  it("names each invalid field", () => {
    const result = parseProductForm(
      form({ sku: "bad sku!", title: "ab", description: "", categorySlug: "", price: "abc", status: "SOLD" }),
      "create",
    );
    expect(result.ok).toBe(false);
    if (!result.ok) expect(Object.keys(result.errors).sort()).toEqual(["categorySlug", "price", "sku", "status", "title"]);
  });

  it("refuses a price above the catalog's limit", () => {
    const result = parseProductForm(form({ ...valid, price: "10.000.000,01" }), "create");
    expect(result).toMatchObject({ ok: false, errors: { price: expect.stringContaining("10.000.000,00") } });
  });
});
