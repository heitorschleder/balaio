"use client";

import Link from "next/link";
import { useActionState } from "react";
import { Notice, SubmitButton } from "@heitorschleder/trama";
import { STATES } from "@/lib/address";
import { checkout, type CheckoutField, type CheckoutState } from "./actions";
import styles from "./cart.module.css";


type TextField = {
  name: CheckoutField;
  label: string;
  maxLength: number;
  autoComplete: string;
  required?: boolean;
  inputMode?: "numeric";
  type?: "email";
  hint?: string;
  readOnly?: boolean;
};

/**
 * `initial` pre-fills the form for a signed-in buyer (ADR 0019); `account` is that buyer, whose email the order
 * takes, so the field is read-only. Guests get an empty form and a way to sign in first.
 */
export function CheckoutForm({
  blocked,
  initial,
  account,
}: {
  blocked: boolean;
  initial: CheckoutState["fields"];
  account: { email: string } | null;
}) {
  const [state, action] = useActionState(checkout, { error: null, fields: initial });

  const input = ({ name, label, maxLength, autoComplete, required = true, inputMode, type, hint, readOnly }: TextField) => (
    <div className="tr-field">
      <label htmlFor={name} className="tr-field__label">
        {label}
      </label>
      <input
        id={name}
        name={name}
        type={type}
        inputMode={inputMode}
        autoComplete={autoComplete}
        required={required}
        maxLength={maxLength}
        defaultValue={state.fields[name] ?? ""}
        readOnly={readOnly}
        className="tr-input"
        aria-describedby={hint ? `${name}-hint` : undefined}
      />
      {hint && (
        <span id={`${name}-hint`} className="tr-field__hint">
          {hint}
        </span>
      )}
    </div>
  );

  return (
    <form action={action} className={styles.checkout} aria-labelledby="checkout-title">
      <h2 id="checkout-title">Checkout</h2>
      <p className="tr-muted">Placing the order holds the items for 15 minutes while you pay.</p>
      {!account && (
        <p className="tr-muted">
          Have an account? <Link href="/account/sign-in?next=/cart">Sign in</Link> to fill in your details and find the order in My
          orders. You can also check out as a guest.
        </p>
      )}
      <div key={state.revision ?? 0} className={styles.checkoutFields}>
        {input({ name: "name", label: "Full name", maxLength: 120, autoComplete: "name" })}
        {account
          ? input({
              name: "email",
              label: "Email",
              maxLength: 254,
              autoComplete: "email",
              type: "email",
              readOnly: true,
              hint: "Your account's email. The order appears in My orders.",
            })
          : input({ name: "email", label: "Email", maxLength: 254, autoComplete: "email", type: "email" })}
        {input({ name: "taxId", label: "CPF", maxLength: 14, autoComplete: "off", inputMode: "numeric", hint: "Goes on the invoice." })}
        <fieldset className={styles.address}>
          <legend className={styles.legend}>Delivery address</legend>
          <div className={styles.pair}>
            {input({ name: "postalCode", label: "CEP", maxLength: 9, autoComplete: "postal-code", inputMode: "numeric" })}
            <div className="tr-field">
              <label htmlFor="state" className="tr-field__label">
                State
              </label>
              <select
                id="state"
                name="state"
                required
                autoComplete="address-level1"
                defaultValue={state.fields.state ?? ""}
                className="tr-input"
              >
                <option value="">Choose…</option>
                {STATES.map((code) => (
                  <option key={code} value={code}>
                    {code}
                  </option>
                ))}
              </select>
            </div>
          </div>
          {input({ name: "city", label: "City", maxLength: 80, autoComplete: "address-level2" })}
          {input({ name: "district", label: "District", maxLength: 80, autoComplete: "address-level3" })}
          <div className={styles.streetPair}>
            {input({ name: "street", label: "Street", maxLength: 160, autoComplete: "address-line1" })}
            {input({ name: "number", label: "Number", maxLength: 20, autoComplete: "off" })}
          </div>
          {input({ name: "complement", label: "Complement (optional)", maxLength: 80, autoComplete: "address-line2", required: false })}
        </fieldset>
      </div>
      {state.error && <Notice tone="error">{state.error}</Notice>}
      {blocked ? (
        <p className="tr-field__hint">Remove the products no longer for sale to place the order.</p>
      ) : (
        <div>
          <SubmitButton pendingLabel="Placing order…">Place order</SubmitButton>
        </div>
      )}
    </form>
  );
}
