import type { IconComponent, Tone } from "@heitorschleder/trama";
import { FileCheck, FileClock, FileExclamationPoint, FileMinus, FileWarning, FileX, FileX2 } from "lucide-react";
import type { InvoiceStatus, OrderInvoice } from "./types";

/** How an invoice's status reads on the order page. */
export const INVOICE_STATUS: Record<InvoiceStatus, { label: string; tone: Tone; icon: IconComponent }> = {
  PENDING: { label: "Issuing", tone: "info", icon: FileClock },
  AUTHORIZED: { label: "Authorized", tone: "success", icon: FileCheck },
  REJECTED: { label: "Rejected", tone: "danger", icon: FileX },
  FAILED: { label: "Not issued", tone: "danger", icon: FileExclamationPoint },
  SKIPPED: { label: "Not issued", tone: "neutral", icon: FileMinus },
  CANCELLED: { label: "Cancelled", tone: "neutral", icon: FileX2 },
  RETURN_REQUIRED: { label: "Return invoice needed", tone: "warning", icon: FileWarning },
};

const SKIP_REASONS: Record<string, string> = {
  NO_TAX_ID: "No CPF was given at checkout, so no invoice was issued.",
  SELLER_NOT_SET_UP: "This seller does not issue invoices through Balaio yet.",
  NO_NCM: "A product has no tax classification yet.",
  ORDER_REFUNDED: "The order was refunded before the invoice was issued.",
};

/** The 44-digit access key in groups of 4, the way a DANFE prints it. */
export function formatAccessKey(key: string): string {
  return key.replace(/(.{4})(?=.)/g, "$1 ");
}

/** "NF-e 27, series 1", or null while the invoice has no number. */
export function invoiceLabel(invoice: OrderInvoice): string | null {
  return invoice.number != null && invoice.series != null ? `NF-e ${invoice.number}, series ${invoice.series}` : null;
}

/** What the buyer reads under an invoice that is not simply authorized. */
export function invoiceNote(invoice: OrderInvoice): string | null {
  switch (invoice.status) {
    case "AUTHORIZED":
      return null;
    case "PENDING":
      return "Issuing the invoice…";
    case "REJECTED":
      return `The sandbox tax authority rejected it: ${invoice.reason ?? "no reason given"}`;
    case "FAILED":
      return `Could not be issued: ${invoice.reason ?? "no reason given"}`;
    case "SKIPPED":
      return SKIP_REASONS[invoice.reason ?? ""] ?? "No invoice was issued.";
    case "CANCELLED":
      return "Cancelled in Talão after the refund.";
    case "RETURN_REQUIRED":
      return `Too late to cancel (${invoice.reason ?? "Talão refused"}). The seller issues a return invoice.`;
  }
}

