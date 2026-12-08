import Link from "next/link";
import { notFound } from "next/navigation";
import { Notice, PageHeader, StatusBadge } from "@heitorschleder/trama";
import { categories as getCategories } from "@/lib/catalog";
import { formatDateTime } from "@/lib/dates";
import { ApiError } from "@/lib/http";
import { idSegment } from "@/lib/ids";
import { priceInputValue } from "@/lib/product-form";
import { sellerApi } from "@/lib/seller-api";
import type { SellerProduct } from "@/lib/types";
import { ProductForm } from "../ProductForm";
import styles from "../products.module.css";
import { STATUS_LABELS } from "../status";

type Props = { params: Promise<{ id: string }>; searchParams: Promise<{ created?: string }> };

async function load(id: string): Promise<SellerProduct> {
  try {
    return (await sellerApi<SellerProduct>(`/seller/products/${idSegment(id)}`)).data;
  } catch (error) {
    if (error instanceof ApiError && (error.status === 404 || error.status === 422)) notFound();
    throw error;
  }
}

export async function generateMetadata({ params }: Props) {
  return { title: (await load((await params).id)).title };
}

export default async function EditProductPage({ params, searchParams }: Props) {
  const { id } = await params;
  const [product, categories] = await Promise.all([load(id), getCategories()]);
  const created = (await searchParams).created === "1";

  return (
    <>
      <PageHeader
        title={product.title}
        badge={<StatusBadge label={STATUS_LABELS[product.status].label} tone={STATUS_LABELS[product.status].tone} icon={STATUS_LABELS[product.status].icon} />}
        linkAs={Link} back={{ href: "/seller/products", label: "Products" }}
      />
      <p className={styles.meta}>
        <span>Created {formatDateTime(product.createdAt)}</span>
        <span>Updated {formatDateTime(product.updatedAt)}</span>
        <span>Version {product.version}</span>
        <Link href={`/seller/stock/${product.id}`}>Stock</Link>
        {product.status === "ACTIVE" && <a href={`/products/${product.id}`}>View in the store</a>}
      </p>
      {created && (
        <div className="tr-section">
          <Notice tone="success">
            Product created.
            {product.status === "DRAFT" && " It is a draft: set the status to Active to put it on sale."}
          </Notice>
        </div>
      )}
      <ProductForm
        mode="update"
        productId={product.id}
        version={product.version}
        categories={categories}
        initial={{
          sku: product.sku,
          title: product.title,
          description: product.description,
          categorySlug: product.categorySlug,
          price: priceInputValue(product.priceMinor),
          status: product.status,
        }}
      />
    </>
  );
}
