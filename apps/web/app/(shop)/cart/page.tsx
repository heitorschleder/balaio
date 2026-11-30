import Link from "next/link";
import { EmptyState } from "@/components/EmptyState";
import { Notice } from "@/components/Notice";
import { PageHeader } from "@/components/PageHeader";
import table from "@/components/table.module.css";
import type { CartState } from "@/lib/cart";
import { currentCart } from "@/lib/cart-cookie";
import { ApiError } from "@/lib/http";
import { formatMinor } from "@/lib/money";
import { problemMessage } from "@/lib/problems";
import styles from "./cart.module.css";
import { CartLineControls } from "./CartLineControls";
import { CheckoutForm } from "./CheckoutForm";

export const metadata = { title: "Cart" };

export default async function CartPage() {
  let state: CartState;
  try {
    state = await currentCart();
  } catch (error) {
    if (!(error instanceof ApiError)) throw error;
    return (
      <>
        <PageHeader title="Cart" />
        <Notice tone="error">{problemMessage(error)}</Notice>
      </>
    );
  }

  if (state.kind === "checked-out") {
    return (
      <>
        <PageHeader title="Cart" />
        <Notice tone="info">
          This cart already became an order. <Link href={`/orders/${state.orderId}`}>Open the order</Link> to pay or check it.
        </Notice>
      </>
    );
  }

  if (state.kind !== "open" || state.cart.items.length === 0) {
    return (
      <>
        <PageHeader title="Cart" />
        <EmptyState title="Your cart is empty">
          <Link href="/">Search the catalog</Link> and add products from their pages.
        </EmptyState>
      </>
    );
  }

  const { cart } = state;
  const blocked = cart.items.some((line) => !line.available);
  const units = cart.items.reduce((sum, line) => sum + line.quantity, 0);

  return (
    <>
      <PageHeader title="Cart" description={units === 1 ? "1 item" : `${units} items`} />
      <div className={styles.layout}>
        <div className={table.wrap}>
          <table className={`${table.table} ${styles.cartTable}`}>
            <thead>
              <tr>
                <th scope="col">Product</th>
                <th scope="col" className={table.num}>
                  Unit price
                </th>
                <th scope="col">Quantity</th>
                <th scope="col" className={table.num}>
                  Total
                </th>
              </tr>
            </thead>
            <tbody>
              {cart.items.map((line) => {
                const label = line.title ?? "this product";
                return (
                  <tr key={line.productId}>
                    <td className={styles.productCell}>
                      {line.available ? (
                        <>
                          <Link href={`/products/${line.productId}`}>{line.title}</Link>
                          <div className="muted">{line.sellerName}</div>
                          {line.unitPriceMinor !== undefined && (
                            <div className={`muted num ${styles.each}`}>{formatMinor(line.unitPriceMinor, cart.currency)} each</div>
                          )}
                        </>
                      ) : (
                        <>
                          <span>Product no longer for sale</span>
                          <div className={styles.unavailable}>Remove it to place the order.</div>
                        </>
                      )}
                    </td>
                    <td className={`${table.num} num ${styles.unitPrice}`}>
                      {line.unitPriceMinor === undefined ? "—" : formatMinor(line.unitPriceMinor, cart.currency)}
                    </td>
                    <td className={styles.quantityCell}>
                      <CartLineControls productId={line.productId} quantity={line.quantity} label={label} available={line.available} />
                    </td>
                    <td className={`${table.num} num`}>
                      {line.lineTotalMinor === undefined ? "—" : formatMinor(line.lineTotalMinor, cart.currency)}
                    </td>
                  </tr>
                );
              })}
            </tbody>
            <tfoot>
              <tr>
                <th scope="row" colSpan={3}>
                  Subtotal
                </th>
                <td className={`${table.num} num ${styles.subtotal}`}>{formatMinor(cart.subtotalMinor, cart.currency)}</td>
              </tr>
            </tfoot>
          </table>
        </div>
        <CheckoutForm blocked={blocked} />
      </div>
    </>
  );
}
