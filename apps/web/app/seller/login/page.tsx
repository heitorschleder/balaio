import type { Metadata } from "next";
import { Notice, SandboxTag } from "@heitorschleder/trama";
import { BalaioMark } from "@/components/BalaioMark";
import { SANDBOX_DESCRIPTION } from "@/lib/sandbox";
import { isSignInReason, SIGN_IN_REASONS } from "@/lib/seller-session";
import { SignInForm } from "./SignInForm";
import styles from "./login.module.css";

export const metadata: Metadata = { title: "Seller sign in" };

export default async function SellerLoginPage({ searchParams }: { searchParams: Promise<{ reason?: string }> }) {
  const { reason } = await searchParams;
  return (
    <main className={styles.page}>
      <div className={styles.panel}>
        <div className={styles.brand}>
          <span className={styles.brandName}>
            <BalaioMark />
            Balaio seller dashboard
          </span>
          <SandboxTag description={SANDBOX_DESCRIPTION} />
        </div>
        <h1>Sign in</h1>
        <p className={styles.intro}>
          Use your seller API key. It stays in a server-side session cookie; scripts in your browser never see it.
        </p>
        {isSignInReason(reason) && (
          <div className="gap-bottom">
            <Notice tone={reason === "signed-out" ? "info" : "error"}>{SIGN_IN_REASONS[reason]}</Notice>
          </div>
        )}
        <SignInForm />
        <p className={styles.footer}>
          {/* Full page loads between the shop and the dashboard (ADR 0014). */}
          {/* eslint-disable-next-line @next/next/no-html-link-for-pages -- a full load on purpose, see above */}
          <a href="/">Back to the storefront</a>
        </p>
      </div>
    </main>
  );
}
