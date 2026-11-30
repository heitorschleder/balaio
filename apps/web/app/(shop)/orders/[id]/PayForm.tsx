"use client";

import { useActionState, useState } from "react";
import { Notice } from "@/components/Notice";
import { SubmitButton } from "@/components/SubmitButton";
import controls from "@/components/controls.module.css";
import type { CardField } from "@/lib/payment";
import { pay, type PayState } from "./actions";
import styles from "./order.module.css";

export function PayForm({ orderId, initialKey }: { orderId: string; initialKey: string }) {
  const [state, action] = useActionState(pay.bind(null, orderId), {
    status: "idle",
    message: "",
    key: initialKey,
    fieldErrors: {},
    kept: { expiry: "", holderName: "" },
  } satisfies PayState);
  const [method, setMethod] = useState<"CARD" | "PIX">("CARD");

  return (
    <form action={action} className="stack" aria-labelledby="pay-title" noValidate>
      <h2 id="pay-title">Pay</h2>
      <fieldset className={styles.methods}>
        <legend className={controls.label}>Payment method</legend>
        {(["CARD", "PIX"] as const).map((value) => (
          <label key={value} className={styles.method}>
            <input type="radio" name="method" value={value} checked={method === value} onChange={() => setMethod(value)} />
            {value === "CARD" ? "Card" : "Pix"}
          </label>
        ))}
      </fieldset>

      {method === "CARD" ? (
        <>
          <Field name="number" label="Card number" error={state.fieldErrors.number} autoComplete="cc-number" inputMode="numeric" />
          <div className={styles.cardRow}>
            <Field name="expiry" label="Expiry (MM/YY)" error={state.fieldErrors.expiry} autoComplete="cc-exp" inputMode="numeric" defaultValue={state.kept.expiry} />
            <Field name="cvc" label="Security code" error={state.fieldErrors.cvc} autoComplete="cc-csc" inputMode="numeric" />
          </div>
          <Field name="holderName" label="Name on card" error={state.fieldErrors.holderName} autoComplete="cc-name" defaultValue={state.kept.holderName} />
          <p className={controls.hint}>
            Sandbox cards: 4111 1111 1111 1111 is approved, a number ending in 0005 is declined. Any future expiry and
            any security code.
          </p>
        </>
      ) : (
        <p className="muted">You get a Pix copy-and-paste code to pay from your bank app. The order is confirmed when the Pix arrives.</p>
      )}

      {state.status === "error" && <Notice tone="error">{state.message}</Notice>}
      <div>
        <SubmitButton pendingLabel={method === "CARD" ? "Paying…" : "Creating Pix code…"}>
          {method === "CARD" ? "Pay by card" : "Pay by Pix"}
        </SubmitButton>
      </div>
    </form>
  );
}

function Field({
  name,
  label,
  error,
  autoComplete,
  inputMode,
  defaultValue,
}: {
  name: CardField;
  label: string;
  error?: string;
  autoComplete: string;
  inputMode?: "numeric";
  defaultValue?: string;
}) {
  const errorId = `${name}-error`;
  return (
    <div className={controls.field}>
      <label htmlFor={name} className={controls.label}>
        {label}
      </label>
      <input
        id={name}
        name={name}
        autoComplete={autoComplete}
        inputMode={inputMode}
        defaultValue={defaultValue}
        className={controls.input}
        aria-invalid={error ? true : undefined}
        aria-describedby={error ? errorId : undefined}
      />
      {error && (
        <span id={errorId} className={controls.fieldError}>
          {error}
        </span>
      )}
    </div>
  );
}
