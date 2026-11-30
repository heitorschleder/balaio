"use server";

import { revalidatePath } from "next/cache";
import { redirect } from "next/navigation";
import { ApiError } from "@/lib/http";
import { idSegment } from "@/lib/ids";
import { parseProductForm, type ProductField } from "@/lib/product-form";
import { problemMessage } from "@/lib/problems";
import { sellerApi } from "@/lib/seller-api";
import type { SellerProduct } from "@/lib/types";

export interface ProductFormState {
  status: "idle" | "error" | "conflict" | "saved";
  message: string;
  errors: Partial<Record<ProductField, string>>;
  /** What the seller typed, refilled after an answer because React resets the form. */
  values: Partial<Record<ProductField, string>>;
  /** The product's version after a save; the next save sends it as If-Match. */
  version?: number;
  /** Counts answers. The form remounts its fields on each, because a reset does not restore a select. */
  revision?: number;
}

const FIELDS: ProductField[] = ["sku", "title", "description", "categorySlug", "price", "status"];

function typed(form: FormData): ProductFormState["values"] {
  return Object.fromEntries(FIELDS.map((name) => [name, String(form.get(name) ?? "")]));
}

/** Problems that belong to one field rather than to the whole form. */
const FIELD_OF: Record<string, ProductField> = {
  "duplicate-sku": "sku",
  "unknown-category": "categorySlug",
};

function failure(error: unknown, values: ProductFormState["values"]): ProductFormState {
  if (!(error instanceof ApiError)) throw error;
  const message = problemMessage(error);
  if (error.type === "version-mismatch") return { status: "conflict", message, errors: {}, values };
  const field = FIELD_OF[error.type];
  if (field) return { status: "error", message: "Check the highlighted field.", errors: { [field]: message }, values };
  return { status: "error", message, errors: {}, values };
}

export async function createProduct(previous: ProductFormState, form: FormData): Promise<ProductFormState> {
  return { ...(await create(form)), revision: (previous.revision ?? 0) + 1 };
}

async function create(form: FormData): Promise<ProductFormState> {
  const values = typed(form);
  const parsed = parseProductForm(form, "create");
  if (!parsed.ok) return { status: "error", message: "Check the highlighted fields.", errors: parsed.errors, values };
  let product: SellerProduct;
  try {
    product = (await sellerApi<SellerProduct>("/seller/products", { method: "POST", body: parsed.body })).data;
  } catch (error) {
    return failure(error, values);
  }
  revalidatePath("/seller/products");
  redirect(`/seller/products/${product.id}?created=1`);
}

/**
 * Saves with If-Match: the version the seller loaded. If someone else saved in between, the catalog
 * answers 412 and nothing is overwritten; the seller reloads and reapplies the change.
 */
export async function updateProduct(id: string, previous: ProductFormState, form: FormData): Promise<ProductFormState> {
  return { ...(await update(id, form)), revision: (previous.revision ?? 0) + 1 };
}

async function update(id: string, form: FormData): Promise<ProductFormState> {
  const values = typed(form);
  const parsed = parseProductForm(form, "update");
  if (!parsed.ok) return { status: "error", message: "Check the highlighted fields.", errors: parsed.errors, values };
  const version = String(form.get("version") ?? "");
  try {
    const { data } = await sellerApi<SellerProduct>(`/seller/products/${idSegment(id)}`, {
      method: "PUT",
      headers: { "If-Match": `"${version}"` },
      body: parsed.body,
    });
    revalidatePath("/seller/products");
    revalidatePath(`/seller/products/${id}`);
    return { status: "saved", message: "Saved.", errors: {}, values, version: data.version };
  } catch (error) {
    return failure(error, values);
  }
}
