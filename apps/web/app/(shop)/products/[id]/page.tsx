import Link from "next/link";
import { notFound } from "next/navigation";
import { Avatar, Icon, PageHeader } from "@heitorschleder/trama";
import { Store } from "lucide-react";
import { product as getProduct, seller as getSeller } from "@/lib/catalog";
import { categoryIcon } from "@/lib/categories";
import { ApiError } from "@/lib/http";
import { formatMinor } from "@/lib/money";
import type { SellerView } from "@/lib/types";
import { AddToCartForm } from "./AddToCartForm";
import { Gallery } from "./Gallery";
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

/** The seller's public figures for the badge; the page still renders without them. */
async function loadSeller(slug: string): Promise<SellerView | null> {
  try {
    return await getSeller(slug);
  } catch (error) {
    if (error instanceof ApiError) return null;
    throw error;
  }
}

export default async function ProductPage({ params }: Props) {
  const product = await load((await params).id);
  const seller = await loadSeller(product.seller.slug);
  return (
    <>
      <PageHeader linkAs={Link} title={product.title} back={{ href: "/", label: "All products" }} />
      <div className={styles.layout}>
        <Gallery images={product.images} category={product.category} />
        <section className={styles.details} aria-label="Product details">
          <p className={`tr-num ${styles.price}`}>{formatMinor(product.priceMinor, product.currency)}</p>
          <AddToCartForm productId={product.id} />

          <div className={styles.seller}>
            <Avatar name={product.seller.name} decorative />
            <div className={styles.sellerText}>
              <span className={styles.sellerLabel}>Sold by</span>
              <Link href={`/sellers/${product.seller.slug}`} className={styles.sellerName}>
                {product.seller.name}
              </Link>
              {seller && (
                <span className="tr-muted">
                  {seller.activeProducts === 1 ? "1 product for sale" : `${seller.activeProducts} products for sale`}
                </span>
              )}
            </div>
            <Link href={`/sellers/${product.seller.slug}`} className={styles.sellerStore}>
              <Icon icon={Store} size="sm" />
              Visit store
            </Link>
          </div>

          <dl className={styles.facts}>
            <dt>Category</dt>
            <dd>
              <Link href={`/?category=${encodeURIComponent(product.category.slug)}`} className={styles.category}>
                <Icon icon={categoryIcon(product.category.slug)} size="sm" />
                {product.category.name}
              </Link>
            </dd>
            <dt>SKU</dt>
            <dd className="tr-mono">{product.sku}</dd>
          </dl>
          <h2 className={styles.descriptionTitle}>Description</h2>
          {product.description ? (
            <p className={styles.description}>{product.description}</p>
          ) : (
            <p className="tr-muted">The seller has not written a description.</p>
          )}
        </section>
      </div>
    </>
  );
}
