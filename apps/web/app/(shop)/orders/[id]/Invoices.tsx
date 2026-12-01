import { buttonClass, CopyButton, Icon, SandboxTag, StatusBadge } from "@heitorschleder/trama";
import { Download, FileText } from "lucide-react";
import { formatAccessKey, INVOICE_STATUS, invoiceLabel, invoiceNote } from "@/lib/invoices";
import { SANDBOX_INVOICE_DESCRIPTION } from "@/lib/sandbox";
import type { OrderInvoice } from "@/lib/types";
import { AutoRefresh } from "./AutoRefresh";
import styles from "./invoices.module.css";

/** One invoice per seller package, issued by Talão once the order is confirmed (ADR 0016). */
export function Invoices({ orderId, invoices }: { orderId: string; invoices: OrderInvoice[] }) {
  return (
    <section className={`tr-section ${styles.invoices}`} aria-labelledby="invoices">
      <div className={styles.title}>
        <h2 id="invoices">Invoices</h2>
        <SandboxTag description={SANDBOX_INVOICE_DESCRIPTION} />
      </div>
      {invoices.some((invoice) => invoice.status === "PENDING") && <AutoRefresh />}
      {invoices.map((invoice) => (
        <InvoiceRow key={invoice.sellerId} orderId={orderId} invoice={invoice} />
      ))}
    </section>
  );
}

function InvoiceRow({ orderId, invoice }: { orderId: string; invoice: OrderInvoice }) {
  const label = invoiceLabel(invoice);
  const note = invoiceNote(invoice);
  const headingId = `invoice-${invoice.sellerId}`;
  return (
    <section className={styles.invoice} aria-labelledby={headingId}>
      <div className={styles.head}>
        <h3 id={headingId}>
          <Icon icon={FileText} size="sm" /> Invoice from {invoice.sellerName}
        </h3>
        <StatusBadge {...INVOICE_STATUS[invoice.status]} />
      </div>
      {(label || invoice.accessKey) && (
        <dl className="tr-details">
          {label && (
            <>
              <dt>Invoice</dt>
              <dd>{label}</dd>
            </>
          )}
          {invoice.accessKey && (
            <>
              <dt>Access key</dt>
              <dd className={styles.key}>
                <span className="tr-mono">{formatAccessKey(invoice.accessKey)}</span>
                <CopyButton value={invoice.accessKey} label="Copy" />
              </dd>
            </>
          )}
        </dl>
      )}
      {note && (
        <p className={invoice.status === "PENDING" ? undefined : "tr-muted"} role={invoice.status === "PENDING" ? "status" : undefined}>
          {note}
        </p>
      )}
      {invoice.status === "AUTHORIZED" && (
        <div>
          <a href={`/orders/${orderId}/invoices/${invoice.sellerId}/xml`} download className={buttonClass("secondary")}>
            <Icon icon={Download} size="sm" /> Download XML
          </a>
        </div>
      )}
    </section>
  );
}
