import Link from "next/link";
import { Suspense, type ReactNode } from "react";
import { SandboxTag } from "@/components/SandboxTag";
import { HeaderSearch } from "./HeaderSearch";
import styles from "./shop.module.css";

export default function ShopLayout({ children }: { children: ReactNode }) {
  return (
    <div className={styles.shell}>
      <header className={styles.header}>
        <div className={styles.bar}>
          <div className={styles.brand}>
            <Link href="/" className={styles.brandLink}>
              Balaio
            </Link>
            <SandboxTag />
          </div>
          <Suspense fallback={<HeaderSearch.Fallback />}>
            <HeaderSearch />
          </Suspense>
          <nav aria-label="Main" className={styles.nav}>
            <Link href="/cart" className={styles.navLink}>
              Cart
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
