import Link from "next/link";
import type { ReactNode } from "react";
import { SandboxTag } from "@/components/SandboxTag";
import controls from "@/components/controls.module.css";
import { getSeller } from "@/lib/seller-api";
import { signOut } from "./actions";
import styles from "./shell.module.css";

export default async function SellerLayout({ children }: { children: ReactNode }) {
  const seller = await getSeller();
  return (
    <div className={styles.shell}>
      <header className={styles.header}>
        <div className={styles.bar}>
          <div className={styles.brand}>
            <Link href="/seller/products" className={styles.brandLink}>
              Balaio seller
            </Link>
            <SandboxTag />
          </div>
          <div className={styles.account}>
            <Link href={`/sellers/${seller.slug}`} className={styles.storeLink} title="Your public store page">
              {seller.name}
            </Link>
            <form action={signOut}>
              <button type="submit" className={`${controls.button} ${controls.secondary}`}>
                Sign out
              </button>
            </form>
          </div>
        </div>
      </header>
      <main className={styles.content}>{children}</main>
    </div>
  );
}
