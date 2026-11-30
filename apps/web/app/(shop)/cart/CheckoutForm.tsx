"use client";

import { useActionState } from "react";
import { Notice } from "@/components/Notice";
import { SubmitButton } from "@/components/SubmitButton";
import controls from "@/components/controls.module.css";
import { checkout, type CheckoutState } from "./actions";
import styles from "./cart.module.css";

const INITIAL: CheckoutState = { error: null, fields: { name: "", email: "" } };

export function CheckoutForm({ blocked }: { blocked: boolean }) {
  const [state, action] = useActionState(checkout, INITIAL);
  return (
    <form action={action} className={styles.checkout} aria-labelledby="checkout-title">
      <h2 id="checkout-title">Checkout</h2>
      <p className="muted">Placing the order holds the items for 15 minutes while you pay.</p>
      <div className={controls.field}>
        <label htmlFor="name" className={controls.label}>
          Full name
        </label>
        <input id="name" name="name" autoComplete="name" required maxLength={120} defaultValue={state.fields.name} className={controls.input} />
      </div>
      <div className={controls.field}>
        <label htmlFor="email" className={controls.label}>
          Email
        </label>
        <input
          id="email"
          name="email"
          type="email"
          autoComplete="email"
          required
          maxLength={254}
          defaultValue={state.fields.email}
          className={controls.input}
        />
      </div>
      {state.error && <Notice tone="error">{state.error}</Notice>}
      {blocked ? (
        <p className={controls.hint}>Remove the products no longer for sale to place the order.</p>
      ) : (
        <div>
          <SubmitButton pendingLabel="Placing order…">Place order</SubmitButton>
        </div>
      )}
    </form>
  );
}
