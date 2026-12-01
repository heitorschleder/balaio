import { CopyButton } from "@heitorschleder/trama";
import { formatDateTime } from "@/lib/dates";
import styles from "./order.module.css";

/** The Pix code to pay from a bank app. The page refreshes on its own until the Pix arrives. */
export function PixPanel({ copyPaste, expiresAt }: { copyPaste: string; expiresAt: string }) {
  return (
    <section className="tr-stack" aria-labelledby="pix-title">
      <h2 id="pix-title">Pay with Pix</h2>
      <p className="tr-muted">
        Copy the code and paste it in your bank app (Pix copia e cola). This page updates when the payment arrives.
      </p>
      <label htmlFor="pix-code" className="tr-field__label">
        Pix code
      </label>
      <textarea id="pix-code" readOnly value={copyPaste} rows={5} className={`tr-input ${styles.pixCode}`} />
      <div className="tr-row">
        <CopyButton value={copyPaste} label="Copy Pix code" />
        <span className="tr-muted">Pay by {formatDateTime(expiresAt)}, or the items go back on sale.</span>
      </div>
    </section>
  );
}
