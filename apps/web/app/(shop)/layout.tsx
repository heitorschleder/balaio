import Link from "next/link";
import { Suspense, type ReactNode } from "react";
import { Avatar, Icon, SandboxTag } from "@heitorschleder/trama";
import { LogIn, ShoppingCart, Store, UserRound } from "lucide-react";
import { BalaioMark } from "@/components/BalaioMark";
import { currentBuyer, readSupportPass, type BuyerState } from "@/lib/buyer-session";
import { currentCart } from "@/lib/cart-cookie";
import { widgetScriptUrl } from "@/lib/prosa-widget";
import { SANDBOX_DESCRIPTION } from "@/lib/sandbox";
import { HeaderSearch, HeaderSearchFallback } from "./HeaderSearch";
import { ProsaWidget } from "./ProsaWidget";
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

/** The header shows the buyer even when the orders service is down; it then falls back to "Sign in". */
async function headerBuyer(): Promise<BuyerState> {
  try {
    return await currentBuyer();
  } catch {
    return { kind: "guest" };
  }
}

function firstName(name: string): string {
  return name.trim().split(/\s+/)[0] ?? name;
}

export default async function ShopLayout({ children }: { children: ReactNode }) {
  const [units, buyer] = await Promise.all([cartUnits(), headerBuyer()]);
  // Read on each request (the layout is dynamic: it reads the cart cookie), never baked into the build.
  const widgetSrc = widgetScriptUrl(process.env.PROSA_WIDGET_URL);
  // Prosa's widget reads this to look up the signed-in buyer's orders (ADR 0019 here, ADR 0013 in Prosa).
  const buyerPass = widgetSrc && buyer.kind === "signed-in" ? await readSupportPass() : null;
  const itemsText = units === 1 ? "1 item" : `${units} items`;
  return (
    <div className={styles.shell}>
      <header className={styles.header}>
        <div className={styles.bar}>
          <div className={styles.brand}>
            <Link href="/" className={styles.brandLink}>
              <BalaioMark />
              Balaio
            </Link>
            <SandboxTag description={SANDBOX_DESCRIPTION} />
          </div>
          <Suspense fallback={<HeaderSearchFallback />}>
            <HeaderSearch />
          </Suspense>
          <nav aria-label="Main" className={styles.nav}>
            <Link href="/cart" className={styles.navLink} aria-label={units ? `Cart, ${itemsText}` : undefined}>
              {/* The count is drawn on the icon; the link's aria-label says it ("Cart, 2 items"). */}
              <span className={styles.cartIcon}>
                <Icon icon={ShoppingCart} size="lg" />
                {units ? (
                  <span className={styles.count} aria-hidden="true">
                    {units > 99 ? "99+" : units}
                  </span>
                ) : null}
              </span>
              <span className={styles.navLabel}>Cart</span>
            </Link>
            {buyer.kind === "signed-in" ? (
              <Link href="/account/orders" className={styles.navLink} aria-label={`My orders, signed in as ${buyer.buyer.name}`}>
                <Avatar name={buyer.buyer.name} size="sm" decorative />
                <span className={styles.navLabel}>{firstName(buyer.buyer.name)}</span>
              </Link>
            ) : buyer.kind === "unknown" ? (
              <Link href="/account/orders" className={styles.navLink}>
                <Icon icon={UserRound} size="lg" />
                <span className={styles.navLabel}>My orders</span>
              </Link>
            ) : (
              <Link href="/account/sign-in" className={styles.navLink}>
                <Icon icon={LogIn} size="lg" />
                <span className={styles.navLabel}>Sign in</span>
              </Link>
            )}
            {/* A full page load, not a client navigation: the support chat Prosa adds to the page is
                for shoppers and must not follow the seller into the dashboard (ADR 0014). */}
            <a href="/seller" className={styles.navLink}>
              <Icon icon={Store} size="lg" />
              <span className={styles.navLabel}>Seller dashboard</span>
            </a>
          </nav>
        </div>
      </header>
      <main className={widgetSrc ? `${styles.content} ${styles.contentWithChat}` : styles.content}>{children}</main>
      {buyerPass ? <meta name="prosa-buyer-pass" content={buyerPass} /> : null}
      {widgetSrc ? <ProsaWidget src={widgetSrc} /> : null}
    </div>
  );
}
