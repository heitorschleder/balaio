"use client";

import Link from "next/link";
import { useActionState } from "react";
import { Icon, Notice, SubmitButton } from "@heitorschleder/trama";
import { ShoppingCart } from "lucide-react";
import { IDLE } from "@/lib/action-result";
import { MAX_QUANTITY } from "@/lib/cart";
import { addToCart } from "../../cart/actions";

export function AddToCartForm({ productId }: { productId: string }) {
  const [state, action] = useActionState(addToCart.bind(null, productId), IDLE);
  return (
    <form action={action} className="tr-stack">
      <div className="tr-row">
        <div className="tr-field">
          <label htmlFor="quantity" className="tr-field__label">
            Quantity
          </label>
          <select id="quantity" name="quantity" defaultValue="1" className="tr-input">
            {Array.from({ length: MAX_QUANTITY }, (_, i) => i + 1).map((n) => (
              <option key={n} value={n}>
                {n}
              </option>
            ))}
          </select>
        </div>
        <SubmitButton pendingLabel="Adding…">
          <Icon icon={ShoppingCart} />
          Add to cart
        </SubmitButton>
      </div>
      {state.status === "error" && <Notice tone="error">{state.message}</Notice>}
      {state.status === "done" && (
        <Notice tone="success">
          {state.message} <Link href="/cart">Go to cart</Link>
        </Notice>
      )}
    </form>
  );
}
