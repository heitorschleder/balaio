import { formatMinor, parseAmount } from "./money";
import type { ProductRequest, ProductStatus } from "./types";

/** Reads the seller's product form. Limits mirror the catalog's ProductRequest validation. */

export type ProductField = "sku" | "title" | "description" | "categorySlug" | "price" | "status";

export type ParsedProduct = { ok: true; body: ProductRequest } | { ok: false; errors: Partial<Record<ProductField, string>> };

export const STATUSES: ProductStatus[] = ["DRAFT", "ACTIVE", "ARCHIVED"];
const MAX_PRICE_MINOR = 1_000_000_000;
const SKU = /^[A-Za-z0-9._-]{1,64}$/;

function text(form: FormData, name: string): string {
  const value = form.get(name);
  return typeof value === "string" ? value.trim() : "";
}

export function parseProductForm(form: FormData, mode: "create" | "update"): ParsedProduct {
  const errors: Partial<Record<ProductField, string>> = {};

  const sku = text(form, "sku");
  if (mode === "create" && !SKU.test(sku)) errors.sku = "Use 1 to 64 letters, digits, dots, dashes or underscores.";

  const title = text(form, "title");
  if (title.length < 3 || title.length > 120) errors.title = "Use 3 to 120 characters.";

  const description = text(form, "description");
  if (description.length > 5000) errors.description = "Use at most 5,000 characters.";

  const categorySlug = text(form, "categorySlug");
  if (!categorySlug) errors.categorySlug = "Choose a category.";

  const price = parseAmount(text(form, "price"));
  if (!price.ok) errors.price = price.error;
  else if (price.minor > MAX_PRICE_MINOR) errors.price = `The highest price is ${formatMinor(MAX_PRICE_MINOR, "BRL")}.`;

  const status = text(form, "status") as ProductStatus;
  if (!STATUSES.includes(status)) errors.status = "Choose a status.";

  if (Object.keys(errors).length > 0 || !price.ok) return { ok: false, errors };
  const body: ProductRequest = { title, description, categorySlug, priceMinor: price.minor, currency: "BRL", status };
  return { ok: true, body: mode === "create" ? { sku, ...body } : body };
}

/** A price as the form shows it: "1.234,50", without the currency symbol. */
export function priceInputValue(minor: number): string {
  return formatMinor(minor, "BRL").replace(/^R\$\s/, "");
}
