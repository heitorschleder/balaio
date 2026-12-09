import Link from "next/link";
import { redirect } from "next/navigation";
import { Button, EmptyState, Icon, Notice, PageHeader, StatusBadge } from "@heitorschleder/trama";
import { LogOut, ShoppingBag } from "lucide-react";
import { currentBuyer } from "@/lib/buyer-session";
import { myOrders } from "@/lib/buyers";
import { formatDateTime } from "@/lib/dates";
import { ApiError } from "@/lib/http";
import { formatMinor } from "@/lib/money";
import { ORDER_STATUS } from "@/lib/order-status";
import { problemMessage } from "@/lib/problems";
import type { BuyerOrderSummary } from "@/lib/types";
import { signOut } from "../actions";
import styles from "./orders.module.css";

export const metadata = { title: "My orders" };

function itemsText(order: BuyerOrderSummary): string {
  const first = order.firstItemTitle ?? "Order";
  const units = order.itemCount === 1 ? "1 item" : `${order.itemCount} items`;
  return `${first} · ${units}`;
}

function SignOutButton() {
  return (
    <form action={signOut}>
      <Button type="submit" variant="secondary">
        <Icon icon={LogOut} />
        Sign out
      </Button>
    </form>
  );
}

export default async function MyOrdersPage() {
  const state = await currentBuyer();
  if (state.kind === "guest") redirect("/account/sign-in?next=/account/orders");
  if (state.kind === "unknown") {
    return (
      <>
        <PageHeader title="My orders" />
        <Notice tone="error">Your orders cannot be loaded because the orders service is not answering. Try again in a moment.</Notice>
      </>
    );
  }

  let orders: BuyerOrderSummary[];
  try {
    orders = await myOrders(state.token);
  } catch (error) {
    if (!(error instanceof ApiError)) throw error;
    return (
      <>
        <PageHeader title="My orders" description={state.buyer.email}>
          <SignOutButton />
        </PageHeader>
        <Notice tone="error">{problemMessage(error)}</Notice>
      </>
    );
  }

  return (
    <>
      <PageHeader title="My orders" description={`Signed in as ${state.buyer.email}`} >
          <SignOutButton />
        </PageHeader>
      {orders.length === 0 ? (
        <EmptyState icon={ShoppingBag} title="No orders yet" action={<Link href="/">Browse the store</Link>}>
          Orders you place while signed in appear here, with their status and tracking. Orders placed as a guest stay
          reachable from their confirmation link.
        </EmptyState>
      ) : (
        <div className="tr-table-wrap">
          <table className="tr-table">
            <thead>
              <tr>
                <th scope="col">Placed</th>
                <th scope="col" className={styles.wide}>
                  Items
                </th>
                <th scope="col" className={`tr-num ${styles.wide}`}>
                  Total
                </th>
                <th scope="col">Status</th>
                <th scope="col" className={styles.wide}>
                  <span className="tr-visually-hidden">Actions</span>
                </th>
              </tr>
            </thead>
            <tbody>
              {orders.map((order) => {
                const status = ORDER_STATUS[order.status];
                return (
                  <tr key={order.id}>
                    <td>
                      <Link href={`/orders/${order.id}`} className="nowrap">
                        {formatDateTime(order.createdAt)}
                      </Link>
                      <div className={styles.narrow}>
                        {itemsText(order)}
                        <div className={styles.narrowTotal}>{formatMinor(order.totalMinor, order.currency)}</div>
                      </div>
                    </td>
                    <td className={styles.wide}>{itemsText(order)}</td>
                    <td className={`tr-num ${styles.wide}`}>
                      <span className="nowrap">{formatMinor(order.totalMinor, order.currency)}</span>
                      {order.refundedMinor != null && (
                        <div className="tr-muted nowrap">{formatMinor(order.refundedMinor, order.currency)} refunded</div>
                      )}
                    </td>
                    <td>
                      <StatusBadge label={status.label} tone={status.tone} icon={status.icon} />
                    </td>
                    <td className={styles.wide}>
                      <Link href={`/orders/${order.id}`} aria-label={`Open the order placed ${formatDateTime(order.createdAt)}`}>
                        {order.status === "CONFIRMED" ? "Track" : "Open"}
                      </Link>
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      )}
    </>
  );
}
