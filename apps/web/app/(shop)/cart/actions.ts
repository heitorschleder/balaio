"use server";

import { revalidatePath } from "next/cache";
import { redirect } from "next/navigation";
import { done, failed, formText, fromError, type ActionResult } from "@/lib/action-result";
import { MAX_QUANTITY, quantityAfterAdding } from "@/lib/cart";
import { currentCart, rememberCart } from "@/lib/cart-cookie";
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

export interface CheckoutState {
  error: string | null;
  fields: { name: string; email: string };
}

/**
 * Places the order and opens it to pay. The cookie keeps pointing at the checked-out cart, so the
 * cart page links back to the order; the next add starts a new cart.
 */
export async function checkout(_previous: CheckoutState, form: FormData): Promise<CheckoutState> {
  const fields = { name: formText(form, "name"), email: formText(form, "email") };
  if (!fields.name || fields.name.length > 120) return { error: "Enter your name (up to 120 characters).", fields };
  if (!EMAIL.test(fields.email) || fields.email.length > 254) return { error: "Enter a valid email address.", fields };

  let orderId: string;
  try {
    const state = await currentCart();
    if (state.kind === "checked-out") {
      orderId = state.orderId;
    } else if (state.kind === "open") {
      orderId = (await orders.checkout(state.cart.id, fields)).id;
    } else {
      return { error: "Your cart is empty. Add a product before checking out.", fields };
    }
  } catch (error) {
    const result = fromError(error);
    return { error: result.status === "error" ? result.message : null, fields };
  }
  revalidatePath("/", "layout");
  redirect(`/orders/${orderId}`);
}
