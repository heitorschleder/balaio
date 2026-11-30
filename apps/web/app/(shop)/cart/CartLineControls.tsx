"use client";

import { useActionState } from "react";
import { SubmitButton } from "@/components/SubmitButton";
import controls from "@/components/controls.module.css";
import { IDLE } from "@/lib/action-result";
import { MAX_QUANTITY } from "@/lib/cart";
import { removeLine, setQuantity } from "./actions";
import styles from "./cart.module.css";

/** Quantity and remove controls for one cart line, with the line's own error message. */
export function CartLineControls({
  productId,
  quantity,
  label,
  available,
}: {
  productId: string;
  quantity: number;
  label: string;
  available: boolean;
}) {
  const [quantityState, updateAction] = useActionState(setQuantity.bind(null, productId), IDLE);
  const [removeState, removeAction] = useActionState(removeLine.bind(null, productId), IDLE);
  const error = [quantityState, removeState].find((state) => state.status === "error");
  const selectId = `quantity-${productId}`;

  return (
    <div className={styles.controls}>
      {available ? (
        <form action={updateAction} className={styles.inlineForm}>
          <label htmlFor={selectId} className="visually-hidden">
            Quantity of {label}
          </label>
          <select key={quantity} id={selectId} name="quantity" defaultValue={quantity} className={controls.input}>
            {Array.from({ length: MAX_QUANTITY }, (_, i) => i + 1).map((n) => (
              <option key={n} value={n}>
                {n}
              </option>
            ))}
          </select>
          <SubmitButton variant="secondary" pendingLabel="Updating…" ariaLabel={`Update the quantity of ${label}`}>
            Update
          </SubmitButton>
        </form>
      ) : (
        <span className="num">{quantity}</span>
      )}
      <form action={removeAction}>
        <SubmitButton variant="secondary" pendingLabel="Removing…" ariaLabel={`Remove ${label}`}>
          Remove
        </SubmitButton>
      </form>
      {error?.status === "error" && (
        <p className={controls.fieldError} role="alert">
          {error.message}
        </p>
      )}
    </div>
  );
}
