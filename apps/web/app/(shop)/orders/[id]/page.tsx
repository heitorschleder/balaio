import Link from "next/link";
import { notFound } from "next/navigation";
import { type ReactNode, Suspense } from "react";
import { CopyButton, Notice, PageHeader, StatusBadge } from "@heitorschleder/trama";
import { CheckoutSteps } from "@/components/CheckoutSteps";
import { formatCep } from "@/lib/address";
import { checkoutStep } from "@/lib/checkout-steps";
import { formatDateTime, TIME_ZONE } from "@/lib/dates";
import { ApiError } from "@/lib/http";
import { formatMinor } from "@/lib/money";
import { ORDER_STATUS } from "@/lib/order-status";
import { getOrder } from "@/lib/orders";
import { newPaymentKey } from "@/lib/payment";
import { loadTracking } from "@/lib/shipping";
import type { DeliveryAddress, OrderView } from "@/lib/types";
import { AutoRefresh } from "./AutoRefresh";
import { CancelOrderButton } from "./CancelOrderButton";
import { Invoices } from "./Invoices";
import { LiveTracking } from "./LiveTracking";
import styles from "./order.module.css";
import { PayForm } from "./PayForm";
import { PixPanel } from "./PixPanel";
import tracking from "./tracking.module.css";

type Props = { params: Promise<{ id: string }> };

const DECLINE_REASONS: Record<string, string> = {
  do_not_honor: "the bank did not approve it",
  insufficient_funds: "insufficient funds",
  expired_card: "the card has expired",
  risk_declined: "it was flagged by the fraud rules",
};

async function load(id: string): Promise<OrderView> {
  try {
    return await getOrder(id);
  } catch (error) {
    if (error instanceof ApiError && (error.status === 404 || error.status === 422)) notFound();
    throw error;
  }
}

export async function generateMetadata({ params }: Props) {
  return { title: `Order ${(await params).id.slice(0, 8)}` };
}

/** Where the browser reaches shipping's tracking socket; read per request, not baked into the build (ADR 0011). */
const SHIPPING_PUBLIC_URL = () => process.env.SHIPPING_PUBLIC_URL ?? "http://localhost:8422";

export default async function OrderPage({ params }: Props) {
  const order = await load((await params).id);
  const status = ORDER_STATUS[order.status];
  const step = checkoutStep(order.status);
  const pix = order.status === "PAYMENT_PENDING" ? order.payment?.pix : undefined;

  return (
    <>
      <PageHeader
        title={
          <>
            Order <span className="tr-mono">{order.id.slice(0, 8)}</span>
          </>
        }
        badge={<StatusBadge {...status} />}
        description={`Placed ${formatDateTime(order.createdAt)} by ${order.buyer.name} (${order.buyer.email})`}
      />
      {step !== "closed" && <CheckoutSteps current={step} />}
      <div className={styles.orderId}>
        <span className="tr-muted">Order number</span>
        <code>{order.id}</code>
        <CopyButton value={order.id} label="Copy" />
      </div>
      <div className={styles.layout}>
        <div className="tr-table-wrap">
          <table className="tr-table">
            <thead>
              <tr>
                <th scope="col">Product</th>
                <th scope="col" className="tr-num">
                  Qty
                </th>
                <th scope="col" className="tr-num">
                  Total
                </th>
              </tr>
            </thead>
            <tbody>
              {order.lines.map((line) => (
                <tr key={line.productId}>
                  <td>
                    <Link href={`/products/${line.productId}`}>{line.title}</Link>
                    <div className="tr-muted">
                      {line.sellerName} · {formatMinor(line.unitPriceMinor, order.currency)} each
                    </div>
                  </td>
                  <td className="tr-num">{line.quantity}</td>
                  <td className="tr-num">{formatMinor(line.lineTotalMinor, order.currency)}</td>
                </tr>
              ))}
            </tbody>
            <tfoot>
              <tr>
                <th scope="row" colSpan={2}>
                  Order total
                </th>
                <td className={`tr-num ${styles.total}`}>{formatMinor(order.totalMinor, order.currency)}</td>
              </tr>
              {order.refundedMinor != null && (
                <tr>
                  <th scope="row" colSpan={2}>
                    Refunded
                  </th>
                  <td className="tr-num">−{formatMinor(order.refundedMinor, order.currency)}</td>
                </tr>
              )}
            </tfoot>
          </table>
        </div>

        <div className={styles.side}>
          <aside className={styles.panel} aria-label="Payment">
            <PaymentPanel order={order} pix={pix} />
          </aside>
          {order.shippingAddress && <AddressPanel address={order.shippingAddress} />}
        </div>
      </div>
      {(order.status === "CONFIRMED" || order.status === "REFUNDED") && (
        // Shipping is read after the rest of the page is sent: a slow shipping service delays only this section.
        <Suspense fallback={<DeliverySection><p role="status">Loading tracking…</p></DeliverySection>}>
          <Delivery orderId={order.id} refunded={order.status === "REFUNDED"} />
        </Suspense>
      )}
      {order.invoices && order.invoices.length > 0 && <Invoices orderId={order.id} invoices={order.invoices} />}
    </>
  );
}

function PaymentPanel({ order, pix }: { order: OrderView; pix?: { copyPaste: string; expiresAt: string } }) {
  const deadline = order.expiresAt && (
    <p className="tr-muted">Pay by {formatDateTime(order.expiresAt)}, or the items go back on sale.</p>
  );

  switch (order.status) {
    case "AWAITING_PAYMENT":
      return (
        <>
          {order.declineReason && (
            <Notice tone="error">
              The last card was declined: {DECLINE_REASONS[order.declineReason] ?? order.declineReason}. Pay with another card or by Pix.
            </Notice>
          )}
          {deadline}
          {/* A fresh key per render: a reload starts a new payment attempt, a resend reuses the key. */}
          <PayForm orderId={order.id} initialKey={newPaymentKey()} />
          <CancelOrderButton orderId={order.id} />
        </>
      );
    case "PAYMENT_PENDING":
      return (
        <>
          <AutoRefresh />
          {pix ? (
            <PixPanel copyPaste={pix.copyPaste} expiresAt={pix.expiresAt} />
          ) : (
            <p role="status">
              Your card payment has not been confirmed yet. This page shows the result when it arrives; you will not be
              charged twice.
            </p>
          )}
          {pix ? <CancelOrderButton orderId={order.id} /> : deadline}
        </>
      );
    case "CONFIRMED":
      return (
        <>
          <Notice tone="success">Paid {paidWith(order)}.</Notice>
          {order.refundedMinor != null && (
            <p className="tr-muted">
              {formatMinor(order.refundedMinor, order.currency)} of it was refunded {refundedTo(order)}. The rest of the
              order stands.
            </p>
          )}
        </>
      );
    case "REFUNDED":
      return (
        <Notice tone="info">
          Refunded in full: {formatMinor(order.refundedMinor ?? order.totalMinor, order.currency)} went back{" "}
          {refundedTo(order)}. Packages not picked up yet were cancelled; any already on their way go back to the seller.
        </Notice>
      );
    case "CANCELLED":
      return (
        <Notice tone="info">
          {order.cancelReason === "EXPIRED"
            ? "This order was not paid in time, so it was cancelled and the items went back on sale."
            : "You cancelled this order. Nothing was charged; a payment that arrives late is refunded."}{" "}
          <Link href="/">Keep shopping</Link>
        </Notice>
      );
  }
}

function paidWith(order: OrderView): string {
  return order.payment?.method === "PIX" ? "by Pix" : "by card";
}

function refundedTo(order: OrderView): string {
  return order.payment?.method === "PIX" ? "to the account that paid the Pix" : "to the card";
}

function AddressPanel({ address }: { address: DeliveryAddress }) {
  return (
    <section className={styles.panel} aria-labelledby="delivery-address">
      <h2 id="delivery-address">Delivery address</h2>
      <address className={tracking.address}>
        {address.recipient}
        <br />
        {address.street}, {address.number}
        {address.complement && <> · {address.complement}</>}
        <br />
        {address.district}, {address.city} – {address.state}
        <br />
        CEP {formatCep(address.postalCode)}
      </address>
    </section>
  );
}

/** Paid orders ship one package per seller; each is followed live (ADR 0009, ADR 0011). */
async function Delivery({ orderId, refunded }: { orderId: string; refunded: boolean }) {
  const result = await loadTracking(orderId);
  return (
    <DeliverySection>
      {!result.ok ? (
        <Notice tone="info">Tracking is unavailable right now. Your order is confirmed; reload this page in a moment.</Notice>
      ) : result.shipments.length === 0 && refunded ? (
        <p>No package was sent for this order.</p>
      ) : result.shipments.length === 0 ? (
        <>
          <AutoRefresh />
          <p role="status">Preparing your shipment. Tracking appears here once the sellers have your order.</p>
        </>
      ) : (
        result.shipments.map((shipment) => (
          <LiveTracking
            key={shipment.trackingCode}
            initial={shipment}
            publicUrl={SHIPPING_PUBLIC_URL()}
            timeZone={TIME_ZONE}
          />
        ))
      )}
    </DeliverySection>
  );
}

function DeliverySection({ children }: { children: ReactNode }) {
  return (
    <section className={`tr-section ${tracking.delivery}`} aria-labelledby="delivery">
      <h2 id="delivery">Delivery</h2>
      {children}
    </section>
  );
}
