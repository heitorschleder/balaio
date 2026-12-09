import Link from "next/link";
import { Notice } from "@heitorschleder/trama";
import { safeNext } from "@/lib/account-form";
import { AccountForm } from "../AccountForm";
import styles from "../account.module.css";

export const metadata = { title: "Sign in" };

type Props = { searchParams: Promise<{ next?: string; reason?: string }> };

export default async function SignInPage({ searchParams }: Props) {
  const { next: rawNext, reason } = await searchParams;
  const next = safeNext(rawNext);
  return (
    <section className={styles.panel} aria-labelledby="sign-in-title">
      <h1 id="sign-in-title">Sign in</h1>
      <p className={styles.intro}>Follow your orders and check out with your details filled in.</p>
      {reason === "signed-out" && (
        <div className={styles.notice}>
          <Notice tone="info">You are signed out.</Notice>
        </div>
      )}
      {reason === "session-ended" && (
        <div className={styles.notice}>
          <Notice tone="info">Your sign-in ended. Sign in again.</Notice>
        </div>
      )}
      <AccountForm mode="sign-in" next={next} />
      <p className={styles.footer}>
        New to Balaio? <Link href={`/account/sign-up?next=${encodeURIComponent(next)}`}>Create an account</Link>
      </p>
    </section>
  );
}
