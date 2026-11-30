"use client";

import Link from "next/link";
import { useActionState } from "react";
import { Notice } from "@/components/Notice";
import { SubmitButton } from "@/components/SubmitButton";
import controls from "@/components/controls.module.css";
import { IDLE } from "@/lib/action-result";
import { MAX_QUANTITY } from "@/lib/cart";
import { addToCart } from "../../cart/actions";

export function AddToCartForm({ productId }: { productId: string }) {
  const [state, action] = useActionState(addToCart.bind(null, productId), IDLE);
  return (
    <form action={action} className="stack">
      <div className={controls.row}>
        <div className={controls.field}>
          <label htmlFor="quantity" className={controls.label}>
            Quantity
          </label>
          <select id="quantity" name="quantity" defaultValue="1" className={controls.input}>
            {Array.from({ length: MAX_QUANTITY }, (_, i) => i + 1).map((n) => (
              <option key={n} value={n}>
                {n}
              </option>
            ))}
          </select>
        </div>
        <SubmitButton pendingLabel="Adding…">Add to cart</SubmitButton>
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
