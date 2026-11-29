"use client";

import { useState, useTransition } from "react";
import controls from "@/components/controls.module.css";
import { cancelOrder } from "./actions";

/** Two steps, because cancelling releases the items and cannot be undone. */
export function CancelOrderButton({ orderId }: { orderId: string }) {
  const [confirming, setConfirming] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [pending, startTransition] = useTransition();

  function confirm() {
    startTransition(async () => {
      const result = await cancelOrder(orderId);
      setError(result.error);
      if (result.error) setConfirming(false);
    });
  }

  return (
    <div className="stack">
      {confirming ? (
        <div className={controls.row}>
          <span>Release the items and cancel?</span>
          <button type="button" className={`${controls.button} ${controls.dangerSolid}`} onClick={confirm} disabled={pending}>
            {pending ? "Cancelling…" : "Cancel order"}
          </button>
          <button type="button" className={`${controls.button} ${controls.secondary}`} onClick={() => setConfirming(false)} disabled={pending}>
            Keep order
          </button>
        </div>
      ) : (
        <div>
          <button type="button" className={`${controls.button} ${controls.danger}`} onClick={() => setConfirming(true)}>
            Cancel order
          </button>
        </div>
      )}
      {error && (
        <p className={controls.fieldError} role="alert">
          {error}
        </p>
      )}
    </div>
  );
}
