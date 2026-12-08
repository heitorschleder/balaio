import Link from "next/link";
import { safeNext } from "@/lib/account-form";
import { AccountForm } from "../AccountForm";
import styles from "../account.module.css";

export const metadata = { title: "Create an account" };

type Props = { searchParams: Promise<{ next?: string }> };

export default async function SignUpPage({ searchParams }: Props) {
  const next = safeNext((await searchParams).next);
  return (
    <section className={styles.panel} aria-labelledby="sign-up-title">
      <h1 id="sign-up-title">Create an account</h1>
      <p className={styles.intro}>
        Sandbox: no e-mail is sent and the address is not verified. Orders you place while signed in appear in My orders.
      </p>
      <AccountForm mode="sign-up" next={next} />
      <p className={styles.footer}>
        Already have an account? <Link href={`/account/sign-in?next=${encodeURIComponent(next)}`}>Sign in</Link>
      </p>
    </section>
  );
}
