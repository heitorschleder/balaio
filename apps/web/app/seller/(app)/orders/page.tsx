import Link from "next/link";
import { EmptyState, Notice, PageHeader, StatusBadge } from "@heitorschleder/trama";
import { PackageSearch, ShoppingBag } from "lucide-react";
import { formatDateTime } from "@/lib/dates";
import { formatMinor } from "@/lib/money";
import { ORDER_STATUS, ORDER_STATUSES } from "@/lib/order-status";
import { getSeller, sellerApi } from "@/lib/seller-api";
import { loadShipmentStates, type SellerShipment } from "@/lib/seller-orders";
import { STATUS_LABELS as SHIPMENT_LABELS } from "@/lib/tracking";
import type { OrderStatus, SellerOrder, SellerOrderPage } from "@/lib/types";
import list from "../products/products.module.css";
import styles from "./orders.module.css";

export const metadata = { title: "Orders" };

const PAGE_SIZE = 20;

type Props = { searchParams: Promise<{ status?: string; page?: string }> };

function listUrl(status: OrderStatus | undefined, page: number): string {
  const params = new URLSearchParams();
  if (status) params.set("status", status);
  if (page > 1) params.set("page", String(page));
  const search = params.toString();
  return search ? `/seller/orders?${search}` : "/seller/orders";
}

function pagedQuery(page: number, status: OrderStatus | undefined): string {
  const params = new URLSearchParams({ page: String(page), size: String(PAGE_SIZE) });
  if (status) params.set("status", status);
  return params.toString();
}

/** What the seller's package is doing. Only a confirmed or refunded order has one. */
function shipmentText(order: SellerOrder, states: Map<string, SellerShipment | null> | null): string {
  if (order.status === "CANCELLED") return "—";
  if (order.status !== "CONFIRMED" && order.status !== "REFUNDED") return "Not paid yet";
  if (!states) return "Unavailable";
  const state = states.get(order.id);
  if (!state) return order.status === "REFUNDED" ? "Not sent" : "Not created yet";
  const label = SHIPMENT_LABELS[state.status];
  return state.returnToSeller ? `${label}, coming back to you` : label;
}

function itemsText(order: SellerOrder): string {
  return order.lines.map((line) => `${line.quantity} × ${line.title}`).join(", ");
}

export default async function SellerOrdersPage({ searchParams }: Props) {
  const raw = await searchParams;
  const status = ORDER_STATUSES.find((value) => value === raw.status);
  const requested = Number(raw.page);
  const page = Number.isInteger(requested) && requested >= 1 ? requested : 1;

  const [{ data }, seller] = await Promise.all([
    sellerApi<SellerOrderPage>(`/seller/orders?${pagedQuery(page, status)}`, { service: "orders" }),
    getSeller(),
  ]);
  const items = data.items;
  const confirmed = items
    .filter((order) => order.status === "CONFIRMED" || order.status === "REFUNDED")
    .map((order) => order.id);
  const states = await loadShipmentStates(confirmed, seller.id);
  // The orders service returns no total: a full page may have a next one (which can turn out empty).
  const hasNext = items.length === PAGE_SIZE;

  return (
    <>
      <PageHeader title="Orders" />

      <nav className={list.filters} aria-label="Filter by status">
        <Link href={listUrl(undefined, 1)} className={list.filter} aria-current={status ? undefined : "page"}>
          All
        </Link>
        {ORDER_STATUSES.map((value) => (
          <Link key={value} href={listUrl(value, 1)} className={list.filter} aria-current={status === value ? "page" : undefined}>
            {ORDER_STATUS[value].label}
          </Link>
        ))}
      </nav>

      {!states && confirmed.length > 0 && (
        <div className={styles.notice}>
          <Notice tone="error">Shipment state could not be loaded. The orders below are still current.</Notice>
        </div>
      )}

      {items.length === 0 ? (
        page > 1 ? (
          <EmptyState icon={PackageSearch} title="No more orders">
            <Link href={listUrl(status, 1)}>Go back to the first page</Link>.
          </EmptyState>
        ) : status ? (
          <EmptyState icon={ORDER_STATUS[status].icon} title={`No ${ORDER_STATUS[status].label.toLowerCase()} orders`}>
            <Link href={listUrl(undefined, 1)}>Show all orders</Link>.
          </EmptyState>
        ) : (
          <EmptyState icon={ShoppingBag} title="No orders yet">
            Orders that include your products appear here as soon as a shopper checks out.
          </EmptyState>
        )
      ) : (
        <div className="tr-table-wrap">
          <table className="tr-table">
            <thead>
              <tr>
                <th scope="col">Order</th>
                <th scope="col" className={list.wide}>
                  Placed
                </th>
                <th scope="col" className={list.wide}>
                  Buyer
                </th>
                <th scope="col" className={list.wide}>
                  Items
                </th>
                <th scope="col" className={`tr-num ${list.wide}`}>
                  Your total
                </th>
                <th scope="col">Status</th>
                <th scope="col" className={list.wide}>
                  Shipment
                </th>
              </tr>
            </thead>
            <tbody>
              {items.map((order) => {
                const orderStatus = ORDER_STATUS[order.status];
                const items = itemsText(order);
                const shipment = shipmentText(order, states);
                const total = formatMinor(order.subtotalMinor, order.currency);
                const refunded = order.refundedMinor != null && (
                  <div className="tr-muted nowrap">{formatMinor(order.refundedMinor, order.currency)} refunded on the order</div>
                );
                return (
                  <tr key={order.id}>
                    <td>
                      <div className="tr-mono nowrap" title={order.id}>
                        {order.id.slice(0, 8)}
                      </div>
                      {/* Phones keep two columns: items and total go under the order, shipment under the status. */}
                      {/* Hidden labels: these lines sit under the "Order" header for a screen reader. */}
                      <div className={`tr-muted tr-truncate ${styles.narrow} ${styles.narrowItems}`} title={items}>
                        <span className="tr-visually-hidden">Items: </span>
                        {items}
                      </div>
                      <div className={`${styles.narrow} ${styles.narrowTotal}`}>
                        <span className="tr-visually-hidden">Your total: </span>
                        {total}
                      </div>
                      <div className={styles.narrow}>{refunded}</div>
                    </td>
                    <td className={`tr-muted nowrap ${list.wide}`}>{formatDateTime(order.createdAt)}</td>
                    <td className={list.wide}>
                      <div className="nowrap">{order.buyerName}</div>
                      {order.destination && (
                        <div className="tr-muted nowrap">
                          {order.destination.city} – {order.destination.state}
                        </div>
                      )}
                    </td>
                    <td className={`tr-truncate ${styles.items} ${list.wide}`} title={items}>
                      {items}
                    </td>
                    <td className={`tr-num ${list.wide}`}>
                      {total}
                      {refunded}
                    </td>
                    <td>
                      <StatusBadge label={orderStatus.label} tone={orderStatus.tone} icon={orderStatus.icon} />
                      <div className={`tr-muted nowrap ${styles.narrow}`}>
                        <span className="tr-visually-hidden">Shipment: </span>
                        {shipment}
                      </div>
                    </td>
                    <td className={`nowrap ${list.wide}`}>{shipment}</td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      )}

      {(page > 1 || hasNext) && (
        <nav className="tr-pager" aria-label="Pages">
          {page > 1 ? <Link href={listUrl(status, page - 1)}>← Previous</Link> : <span />}
          <span className="tr-muted">Page {page}</span>
          {hasNext ? <Link href={listUrl(status, page + 1)}>Next →</Link> : <span />}
        </nav>
      )}
    </>
  );
}
