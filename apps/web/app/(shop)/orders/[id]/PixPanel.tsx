import { CopyButton } from "@/components/CopyButton";
import controls from "@/components/controls.module.css";
import { formatDateTime } from "@/lib/dates";
import styles from "./order.module.css";

/** The Pix code to pay from a bank app. The page refreshes on its own until the Pix arrives. */
export function PixPanel({ copyPaste, expiresAt }: { copyPaste: string; expiresAt: string }) {
  return (
    <section className="stack" aria-labelledby="pix-title">
      <h2 id="pix-title">Pay with Pix</h2>
      <p className="muted">
        Copy the code and paste it in your bank app (Pix copia e cola). This page updates when the payment arrives.
      </p>
      <label htmlFor="pix-code" className={controls.label}>
        Pix code
      </label>
      <textarea id="pix-code" readOnly value={copyPaste} rows={5} className={`${controls.input} ${styles.pixCode}`} />
      <div className={controls.row}>
        <CopyButton value={copyPaste} label="Copy Pix code" />
        <span className="muted">Pay by {formatDateTime(expiresAt)}, or the items go back on sale.</span>
      </div>
    </section>
  );
}
