import { Avatar, Icon, Notice, SandboxTag } from "@heitorschleder/trama";
import { LogOut } from "lucide-react";
import Link from "next/link";
import type { ReactNode } from "react";
import { BalaioMark } from "@/components/BalaioMark";
import { SANDBOX_DESCRIPTION } from "@/lib/sandbox";
import { loadSeller } from "@/lib/seller-api";
import { signOut } from "./actions";
import { NavLinks } from "./NavLinks";
import styles from "./shell.module.css";

export default async function SellerLayout({ children }: { children: ReactNode }) {
  const result = await loadSeller();
  return (
    <div className={styles.shell}>
      <aside className={styles.sidebar}>
        <div className={styles.brand}>
          <Link href="/seller/products" className={styles.brandLink}>
            <BalaioMark />
            <span>
              Balaio <span className={styles.brandSub}>seller</span>
            </span>
          </Link>
          <SandboxTag description={SANDBOX_DESCRIPTION} />
        </div>
        <nav aria-label="Seller dashboard" className={styles.nav}>
          <NavLinks />
        </nav>
        <div className={styles.account}>
          {result.ok && (
            <div className={styles.who}>
              <Avatar name={result.seller.name} size="sm" decorative />
              <Link href={`/sellers/${result.seller.slug}`} className={styles.storeLink} title="Your public store page">
                {result.seller.name}
              </Link>
            </div>
          )}
          <form action={signOut}>
            <button type="submit" className={`tr-button tr-button--secondary ${styles.signOut}`}>
              <Icon icon={LogOut} />
              Sign out
            </button>
          </form>
        </div>
      </aside>
      <main className={styles.content}>
        {result.ok ? children : <Notice tone="error">{result.message} Reload the page when it is back.</Notice>}
      </main>
    </div>
  );
}
