import Link from "next/link";
import { Suspense, type ReactNode } from "react";
import { SandboxTag } from "@heitorschleder/trama";
import { SANDBOX_DESCRIPTION } from "@/lib/sandbox";
import { currentCart } from "@/lib/cart-cookie";
import { HeaderSearch } from "./HeaderSearch";
import styles from "./shop.module.css";

/** Units in the shopper's cart, or null when there is no cart or the orders service is down. */
async function cartUnits(): Promise<number | null> {
  try {
    const state = await currentCart();
    return state.kind === "open" ? state.cart.items.reduce((sum, line) => sum + line.quantity, 0) : null;
  } catch {
    // The header must render even when orders is down; the cart page explains the outage.
    return null;
  }
}

export default async function ShopLayout({ children }: { children: ReactNode }) {
  const units = await cartUnits();
  return (
    <div className={styles.shell}>
      <header className={styles.header}>
        <div className={styles.bar}>
          <div className={styles.brand}>
            <Link href="/" className={styles.brandLink}>
              Balaio
            </Link>
            <SandboxTag description={SANDBOX_DESCRIPTION} />
          </div>
          <Suspense fallback={<HeaderSearch.Fallback />}>
            <HeaderSearch />
          </Suspense>
          <nav aria-label="Main" className={styles.nav}>
            <Link href="/cart" className={styles.navLink}>
              Cart
              {units ? (
                <span className={styles.count}>
                  ({units}
                  <span className="tr-visually-hidden"> {units === 1 ? "item" : "items"}</span>)
                </span>
              ) : null}
            </Link>
            <Link href="/seller" className={styles.navLink}>
              Seller dashboard
            </Link>
          </nav>
        </div>
      </header>
      <main className={styles.content}>{children}</main>
    </div>
  );
}
