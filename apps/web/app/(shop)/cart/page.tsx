import Link from "next/link";
import { EmptyState, Notice, PageHeader } from "@heitorschleder/trama";
import { ShoppingCart } from "lucide-react";
import { CheckoutSteps } from "@/components/CheckoutSteps";
import type { CartState } from "@/lib/cart";
import { currentBuyer } from "@/lib/buyer-session";
import { currentCart } from "@/lib/cart-cookie";
import { checkoutFieldsFor } from "@/lib/checkout-defaults";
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
        <EmptyState icon={ShoppingCart} title="Your cart is empty">
          <Link href="/">Search the catalog</Link> and add products from their pages.
        </EmptyState>
      </>
    );
  }

  const { cart } = state;
  // Pre-fill for a signed-in buyer. If the orders service cannot say who it is, the form starts empty and the
  // checkout itself decides (a session that ended is refused there, never turned into a guest order).
  const buyer = await currentBuyer().catch(() => ({ kind: "guest" }) as const);
  const profile = buyer.kind === "signed-in" ? buyer.buyer : null;
  const blocked = cart.items.some((line) => !line.available);
  const units = cart.items.reduce((sum, line) => sum + line.quantity, 0);

  return (
    <>
      <PageHeader title="Cart" description={units === 1 ? "1 item" : `${units} items`} />
      <CheckoutSteps current="address" />
      <div className={styles.layout}>
        <div className="tr-table-wrap">
          <table className={`tr-table ${styles.cartTable}`}>
            <thead>
              <tr>
                <th scope="col">Product</th>
                <th scope="col" className="tr-num">
                  Unit price
                </th>
                <th scope="col">Quantity</th>
                <th scope="col" className="tr-num">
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
                          <div className="tr-muted">{line.sellerName}</div>
                          {line.unitPriceMinor !== undefined && (
                            <div className={`tr-muted tr-num ${styles.each}`}>{formatMinor(line.unitPriceMinor, cart.currency)} each</div>
                          )}
                        </>
                      ) : (
                        <>
                          <span>Product no longer for sale</span>
                          <div className={styles.unavailable}>Remove it to place the order.</div>
                        </>
                      )}
                    </td>
                    <td className={`tr-num ${styles.unitPrice}`}>
                      {line.unitPriceMinor === undefined ? "—" : formatMinor(line.unitPriceMinor, cart.currency)}
                    </td>
                    <td className={styles.quantityCell}>
                      <CartLineControls productId={line.productId} quantity={line.quantity} label={label} available={line.available} />
                    </td>
                    <td className="tr-num">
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
                <td className={`tr-num ${styles.subtotal}`}>{formatMinor(cart.subtotalMinor, cart.currency)}</td>
              </tr>
            </tfoot>
          </table>
        </div>
        <CheckoutForm blocked={blocked} initial={checkoutFieldsFor(profile)} account={profile && { email: profile.email }} />
      </div>
    </>
  );
}
