import Link from "next/link";
import { notFound } from "next/navigation";
import { PageHeader } from "@heitorschleder/trama";
import { product as getProduct } from "@/lib/catalog";
import { ApiError } from "@/lib/http";
import { formatMinor } from "@/lib/money";
import { AddToCartForm } from "./AddToCartForm";
import styles from "./product.module.css";

type Props = { params: Promise<{ id: string }> };

async function load(id: string) {
  try {
    return await getProduct(id);
  } catch (error) {
    // 404 for an unknown or unpublished product, 422 for an id that is not a UUID.
    if (error instanceof ApiError && (error.status === 404 || error.status === 422)) notFound();
    throw error;
  }
}

export async function generateMetadata({ params }: Props) {
  return { title: (await load((await params).id)).title };
}

export default async function ProductPage({ params }: Props) {
  const product = await load((await params).id);
  return (
    <>
      <PageHeader title={product.title} linkAs={Link} back={{ href: "/", label: "All products" }} />
      <div className={styles.layout}>
        <section className={styles.details} aria-label="Product details">
          <dl className={styles.facts}>
            <dt>Seller</dt>
            <dd>
              <Link href={`/sellers/${product.seller.slug}`}>{product.seller.name}</Link>
            </dd>
            <dt>Category</dt>
            <dd>
              <Link href={`/?category=${encodeURIComponent(product.category.slug)}`}>{product.category.name}</Link>
            </dd>
            <dt>SKU</dt>
            <dd className="tr-mono">{product.sku}</dd>
          </dl>
          {product.description ? (
            <p className={styles.description}>{product.description}</p>
          ) : (
            <p className="tr-muted">The seller has not written a description.</p>
          )}
        </section>
        <aside className={styles.buy} aria-label="Buy">
          <p className={`tr-num ${styles.price}`}>{formatMinor(product.priceMinor, product.currency)}</p>
          <AddToCartForm productId={product.id} />
        </aside>
      </div>
    </>
  );
}
