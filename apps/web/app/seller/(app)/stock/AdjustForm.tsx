"use client";

import { useActionState } from "react";
import { Icon, Notice, SubmitButton } from "@heitorschleder/trama";
import { PackageMinus, PackagePlus } from "lucide-react";
import { MAX_REASON, MAX_UNITS, type AdjustmentField } from "@/lib/stock";
import { adjustStock, type AdjustState } from "./actions";
import styles from "./stock.module.css";

/** Receive or write off units of one product, with a reason that goes into the stock history. */
export function AdjustForm({ productId, initialKey }: { productId: string; initialKey: string }) {
  const initial: AdjustState = { status: "idle", message: "", key: initialKey, errors: {}, values: {} };
  const [state, formAction] = useActionState(adjustStock.bind(null, productId), initial);
  const value = (name: AdjustmentField, fallback = "") => state.values[name] ?? fallback;
  const invalid = (name: AdjustmentField) =>
    state.errors[name] ? { "aria-invalid": true as const, "aria-describedby": `${name}-error` } : {};
  const error = (name: AdjustmentField) =>
    state.errors[name] && (
      <span id={`${name}-error`} className="tr-field__error">
        {state.errors[name]}
      </span>
    );
  const direction = value("direction", "receive");

  return (
    // Remounted on every answer: React resets a form after its action, and a remount is what brings back the
    // radio choice and what was typed (from state.values) after an error, or empty fields after a success.
    <form key={state.revision ?? 0} action={formAction} className={styles.form} noValidate>
      <fieldset className={styles.directions} {...invalid("direction")}>
        <legend className="tr-field__label">Change</legend>
        <label className={styles.direction}>
          <input type="radio" name="direction" value="receive" defaultChecked={direction === "receive"} />
          <Icon icon={PackagePlus} />
          Receive
        </label>
        <label className={styles.direction}>
          <input type="radio" name="direction" value="write-off" defaultChecked={direction === "write-off"} />
          <Icon icon={PackageMinus} />
          Write off
        </label>
      </fieldset>
      {error("direction")}

      <div className={styles.row}>
        <div className="tr-field">
          <label htmlFor="quantity" className="tr-field__label">
            Units
          </label>
          <input id="quantity" name="quantity" inputMode="numeric" className="tr-input tr-num" defaultValue={value("quantity")} max={MAX_UNITS} {...invalid("quantity")} />
          {error("quantity")}
        </div>
        <div className="tr-field">
          <label htmlFor="reason" className="tr-field__label">
            Reason
          </label>
          <input id="reason" name="reason" className="tr-input" maxLength={MAX_REASON} defaultValue={value("reason")} placeholder="Delivery from supplier, damaged in transit…" {...invalid("reason")} />
          {error("reason")}
        </div>
      </div>
      <span className="tr-field__hint">Reserved units belong to unpaid orders and cannot be written off.</span>

      <div>
        <SubmitButton pendingLabel="Saving…">Save change</SubmitButton>
      </div>
      <div aria-live="polite">
        {state.status === "error" && <Notice tone="error">{state.message}</Notice>}
        {state.status === "done" && <Notice tone="success">{state.message}</Notice>}
      </div>
    </form>
  );
}
