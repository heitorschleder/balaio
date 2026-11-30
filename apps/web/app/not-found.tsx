import Link from "next/link";

export default function NotFound() {
  return (
    <main style={{ padding: "var(--space-6) var(--space-4)" }} className="stack">
      <h1>Page not found</h1>
      <p className="muted">
        There is no page at this address. Go to the <Link href="/">storefront</Link> or the{" "}
        <Link href="/seller">seller dashboard</Link>.
      </p>
    </main>
  );
}
