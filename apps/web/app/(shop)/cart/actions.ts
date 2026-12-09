"use server";

import { revalidatePath } from "next/cache";
import { redirect } from "next/navigation";
import { done, failed, formText, fromError, type ActionResult } from "@/lib/action-result";
import { ADDRESS_FIELDS, parseAddress } from "@/lib/address";
import { MAX_QUANTITY, quantityAfterAdding } from "@/lib/cart";
import { endBuyerSession, readBuyerToken } from "@/lib/buyer-session";
import { currentCart, rememberCart } from "@/lib/cart-cookie";
import { ApiError } from "@/lib/http";
import { normalizeCpf } from "@/lib/cpf";
import * as orders from "@/lib/orders";

const EMAIL = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

function quantityFrom(form: FormData): number | null {
  const quantity = Number(formText(form, "quantity"));
  return Number.isInteger(quantity) && quantity >= 1 && quantity <= MAX_QUANTITY ? quantity : null;
}

/** The open cart, or a new one when the cookie has none, an unknown one or a checked-out one. */
async function openCartForWriting() {
  const state = await currentCart();
  if (state.kind === "open") return state.cart;
  const cart = await orders.createCart();
  await rememberCart(cart.id);
  return cart;
}

export async function addToCart(productId: string, _previous: ActionResult, form: FormData): Promise<ActionResult> {
  const added = quantityFrom(form);
  if (added === null) return failed(`Choose a quantity from 1 to ${MAX_QUANTITY}.`);
  try {
    const cart = await openCartForWriting();
    const current = cart.items.find((line) => line.productId === productId)?.quantity ?? 0;
    const quantity = quantityAfterAdding(current, added);
    if (quantity === null) return failed(`Your cart already has ${MAX_QUANTITY} of this product, the most one order takes.`);
    await orders.setItem(cart.id, productId, quantity);
    revalidatePath("/", "layout");
    return done(
      quantity === current + added
        ? `Added to your cart. You have ${quantity} of this product.`
        : `Your cart now has ${quantity} of this product, the most one order takes.`,
    );
  } catch (error) {
    return fromError(error);
  }
}

export async function setQuantity(productId: string, _previous: ActionResult, form: FormData): Promise<ActionResult> {
  const quantity = quantityFrom(form);
  if (quantity === null) return failed(`Choose a quantity from 1 to ${MAX_QUANTITY}.`);
  try {
    const state = await currentCart();
    if (state.kind !== "open") return failed("Your cart changed. Reload the page.");
    await orders.setItem(state.cart.id, productId, quantity);
    revalidatePath("/", "layout");
    return done("Quantity updated.");
  } catch (error) {
    return fromError(error);
  }
}

export async function removeLine(productId: string): Promise<ActionResult> {
  try {
    const state = await currentCart();
    if (state.kind !== "open") return failed("Your cart changed. Reload the page.");
    await orders.removeItem(state.cart.id, productId);
    revalidatePath("/", "layout");
    return done("Removed.");
  } catch (error) {
    return fromError(error);
  }
}

export type CheckoutField = "name" | "email" | "taxId" | (typeof ADDRESS_FIELDS)[number];

export interface CheckoutState {
  error: string | null;
  /** What the shopper typed, given back so a refusal does not empty the form. */
  fields: Partial<Record<CheckoutField, string>>;
  /** Bumped on every refusal so the form remounts with the fields above (a reset would empty the select). */
  revision?: number;
}

/**
 * Places the order and opens it to pay. The cookie keeps pointing at the checked-out cart, so the
 * cart page links back to the order; the next add starts a new cart.
 */
export async function checkout(previous: CheckoutState, form: FormData): Promise<CheckoutState> {
  const refused = (error: string | null): CheckoutState => ({ error, fields, revision: (previous.revision ?? 0) + 1 });
  const buyer = { name: formText(form, "name"), email: formText(form, "email") };
  const fields: CheckoutState["fields"] = { ...buyer, taxId: formText(form, "taxId") };
  for (const name of ADDRESS_FIELDS) fields[name] = formText(form, name);
  if (!buyer.name || buyer.name.length > 120) return refused("Enter your name (up to 120 characters).");
  if (!EMAIL.test(buyer.email) || buyer.email.length > 254) return refused("Enter a valid email address.");
  // Optional in the API, asked for here: it goes on the sellers' invoices (ADR 0016).
  const taxId = normalizeCpf(fields.taxId ?? "");
  if (!taxId) return refused("Check the CPF: it has 11 digits and they must match.");
  const address = parseAddress(form);
  if (!address.ok) return refused(address.error);

  let orderId: string;
  // Signed in: the order goes to the buyer's account (ADR 0019). A guest has no cookie and checks out as before.
  const buyerToken = (await readBuyerToken()) ?? undefined;
  try {
    const state = await currentCart();
    if (state.kind === "checked-out") {
      orderId = state.orderId;
    } else if (state.kind === "open") {
      orderId = (await orders.checkout(state.cart.id, { ...buyer, taxId }, address.address, buyerToken)).id;
    } else {
      return refused("Your cart is empty. Add a product before checking out.");
    }
  } catch (error) {
    if (buyerToken && error instanceof ApiError && error.status === 401) {
      // Never place the order as a guest behind the buyer's back: they sign in again, or check out as a guest.
      await endBuyerSession();
      revalidatePath("/", "layout");
      return refused("Your sign-in ended, so the order was not placed. Sign in again, or place it as a guest.");
    }
    const result = fromError(error);
    return refused(result.status === "error" ? result.message : null);
  }
  revalidatePath("/", "layout");
  redirect(`/orders/${orderId}`);
}
