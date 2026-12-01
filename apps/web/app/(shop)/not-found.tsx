import Link from "next/link";

/** An unknown or unpublished product, or a seller that does not exist. */
export default function ShopNotFound() {
  return (
    <section className="tr-stack">
      <h1>Not found</h1>
      <p className="tr-muted">
        This product or seller does not exist, or the seller took it off sale. <Link href="/">Search all products</Link>.
      </p>
    </section>
  );
}
