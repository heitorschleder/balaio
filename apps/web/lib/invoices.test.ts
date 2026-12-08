import { describe, expect, it } from "vitest";
import { formatAccessKey, INVOICE_STATUS, invoiceLabel, invoiceNote } from "./invoices";
import type { OrderInvoice } from "./types";

const KEY = "41261228374651000160550010000000011000000017";

const invoice = (overrides: Partial<OrderInvoice>): OrderInvoice => ({
  sellerId: "00000000-0000-4000-b000-000000000001",
  sellerName: "Casa Aroma",
  status: "AUTHORIZED",
  ...overrides,
});

describe("formatAccessKey", () => {
  it("groups the 44 digits by 4, as printed on a DANFE", () => {
    expect(formatAccessKey(KEY)).toBe("4126 1228 3746 5100 0160 5500 1000 0000 0110 0000 0017");
  });
});

describe("invoiceLabel", () => {
  it("names the number and the series", () => {
    expect(invoiceLabel(invoice({ series: 1, number: 27 }))).toBe("NF-e 27, series 1");
  });

  it("is null before Talão numbered it", () => {
    expect(invoiceLabel(invoice({ status: "PENDING" }))).toBeNull();
  });
});

describe("invoiceNote", () => {
  it("says nothing more for an authorized invoice", () => {
    expect(invoiceNote(invoice({ series: 1, number: 1, accessKey: KEY }))).toBeNull();
  });

  it("says the invoice is on its way while pending", () => {
    expect(invoiceNote(invoice({ status: "PENDING" }))).toBe("Issuing the invoice…");
  });

  it("gives the tax authority's reason for a rejection", () => {
    expect(invoiceNote(invoice({ status: "REJECTED", reason: "539: Duplicidade de NF-e" }))).toBe(
      "The sandbox tax authority rejected it: 539: Duplicidade de NF-e",
    );
  });

  it("gives Talão's reason when it could not be issued", () => {
    expect(invoiceNote(invoice({ status: "FAILED", reason: "recipient.uf must be a state" }))).toBe(
      "Could not be issued: recipient.uf must be a state",
    );
  });

  it("explains each reason an invoice was skipped", () => {
    expect(invoiceNote(invoice({ status: "SKIPPED", reason: "NO_TAX_ID" }))).toBe(
      "No CPF was given at checkout, so no invoice was issued.",
    );
    expect(invoiceNote(invoice({ status: "SKIPPED", reason: "SELLER_NOT_SET_UP" }))).toBe(
      "This seller does not issue invoices through Balaio yet.",
    );
    expect(invoiceNote(invoice({ status: "SKIPPED", reason: "NO_NCM" }))).toBe("A product has no tax classification yet.");
    expect(invoiceNote(invoice({ status: "SKIPPED", reason: "ORDER_REFUNDED" }))).toBe(
      "The order was refunded before the invoice was issued.",
    );
    expect(invoiceNote(invoice({ status: "SKIPPED", reason: "SOMETHING_NEW" }))).toBe("No invoice was issued.");
  });
});

describe("INVOICE_STATUS", () => {
  it("has a label for every status", () => {
    expect(Object.keys(INVOICE_STATUS).sort()).toEqual(["AUTHORIZED", "CANCELLED", "FAILED", "PENDING", "REJECTED", "RETURN_REQUIRED", "SKIPPED"]);
    expect(INVOICE_STATUS.AUTHORIZED.label).toBe("Authorized");
  });

  it("says a cancelled invoice was cancelled because of the refund", () => {
    expect(invoiceNote(invoice({ status: "CANCELLED", series: 1, number: 3, accessKey: KEY }))).toBe(
      "Cancelled in Talão after the refund.",
    );
  });

  it("says the seller owes a return invoice when Talão no longer cancels it", () => {
    expect(
      invoiceNote(invoice({ status: "RETURN_REQUIRED", reason: "authorized more than 24 hours ago", series: 1, number: 3 })),
    ).toBe("Too late to cancel (authorized more than 24 hours ago). The seller issues a return invoice.");
  });
});

describe("INVOICE_STATUS after a refund", () => {
  it("labels the two refund outcomes", () => {
    expect(INVOICE_STATUS.CANCELLED.label).toBe("Cancelled");
    expect(INVOICE_STATUS.RETURN_REQUIRED.label).toBe("Return invoice needed");
    expect(INVOICE_STATUS.RETURN_REQUIRED.tone).toBe("warning");
  });
});
