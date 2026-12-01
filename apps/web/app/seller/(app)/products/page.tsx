import Link from "next/link";
import { buttonClass, EmptyState, Icon, Notice, PageHeader, StatCard, StatusBadge } from "@heitorschleder/trama";
import { Archive, CircleCheck, FilePen, PackagePlus, PackageSearch, Plus } from "lucide-react";
import { categories as getCategories } from "@/lib/catalog";
import { formatDateTime } from "@/lib/dates";
import { formatMinor } from "@/lib/money";
import { STATUSES } from "@/lib/product-form";
import { loadSellerSummary, sellerApi } from "@/lib/seller-api";
import type { ProductStatus, SellerProductPage } from "@/lib/types";
import styles from "./products.module.css";
import { STATUS_LABELS } from "./status";

export const metadata = { title: "Products" };

const PAGE_SIZE = 20;

type Props = { searchParams: Promise<{ status?: string; page?: string }> };

function listUrl(status: ProductStatus | undefined, page: number): string {
  const params = new URLSearchParams();
  if (status) params.set("status", status);
  if (page > 1) params.set("page", String(page));
  const search = params.toString();
  return search ? `/seller/products?${search}` : "/seller/products";
}

export default async function SellerProductsPage({ searchParams }: Props) {
  const raw = await searchParams;
  const status = STATUSES.find((value) => value === raw.status);
  const requested = Number(raw.page);
  const page = Number.isInteger(requested) && requested >= 1 ? requested : 1;

  const [{ data }, categories, summary] = await Promise.all([
    sellerApi<SellerProductPage>(`/seller/products?${pagedQuery(page, status)}`),
    getCategories(),
    loadSellerSummary(),
  ]);
  const categoryNames = new Map(categories.map((category) => [category.slug, category.name]));
  const items = data.items;
  // The catalog returns no total: a full page may have a next one (which can turn out empty).
  const hasNext = items.length === PAGE_SIZE;

  return (
    <>
      <PageHeader title="Products">
        <Link href="/seller/products/new" className={buttonClass("primary")}>
          <Icon icon={Plus} />
          New product
        </Link>
      </PageHeader>

      {summary ? (
        <div className={`tr-stat-row ${styles.summary}`}>
          <StatCard label="Active" value={summary.active} icon={CircleCheck} />
          <StatCard label="Drafts" value={summary.draft} icon={FilePen} />
          <StatCard label="Archived" value={summary.archived} icon={Archive} />
        </div>
      ) : (
        <div className={styles.summary}>
          <Notice tone="error">Your product counts could not be loaded. The list below is still current.</Notice>
        </div>
      )}

      <nav className={styles.filters} aria-label="Filter by status">
        <Link href={listUrl(undefined, 1)} className={styles.filter} aria-current={status ? undefined : "page"}>
          All
        </Link>
        {STATUSES.map((value) => (
          <Link key={value} href={listUrl(value, 1)} className={styles.filter} aria-current={status === value ? "page" : undefined}>
            {STATUS_LABELS[value].label}
          </Link>
        ))}
      </nav>

      {items.length === 0 ? (
        page > 1 ? (
          <EmptyState icon={PackageSearch} title="No more products">
            <Link href={listUrl(status, 1)}>Go back to the first page</Link>.
          </EmptyState>
        ) : status ? (
          <EmptyState icon={STATUS_LABELS[status].icon} title={`No ${STATUS_LABELS[status].label.toLowerCase()} products`}>
            {STATUS_LABELS[status].help} <Link href={listUrl(undefined, 1)}>Show all products</Link>.
          </EmptyState>
        ) : (
          <EmptyState icon={PackagePlus} title="You have no products yet">
            <Link href="/seller/products/new">Create your first product</Link>. It starts as a draft until you set it to
            Active.
          </EmptyState>
        )
      ) : (
        <div className="tr-table-wrap">
          <table className="tr-table">
            <thead>
              <tr>
                <th scope="col" className={styles.wide}>
                  SKU
                </th>
                <th scope="col">Title</th>
                <th scope="col" className={styles.wide}>
                  Category
                </th>
                <th scope="col" className="tr-num">
                  Price
                </th>
                <th scope="col">Status</th>
                <th scope="col" className={styles.wide}>
                  Updated
                </th>
              </tr>
            </thead>
            <tbody>
              {items.map((product) => (
                <tr key={product.id}>
                  <td className={`tr-mono nowrap ${styles.wide}`}>{product.sku}</td>
                  <td className={`tr-truncate ${styles.title}`}>
                    <Link href={`/seller/products/${product.id}`} title={product.title}>
                      {product.title}
                    </Link>
                  </td>
                  <td className={`nowrap ${styles.wide}`}>{categoryNames.get(product.categorySlug) ?? product.categorySlug}</td>
                  <td className="tr-num">{formatMinor(product.priceMinor, product.currency)}</td>
                  <td>
                    <StatusBadge label={STATUS_LABELS[product.status].label} tone={STATUS_LABELS[product.status].tone} icon={STATUS_LABELS[product.status].icon} />
                  </td>
                  <td className={`tr-muted nowrap ${styles.wide}`}>{formatDateTime(product.updatedAt)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      {(page > 1 || hasNext) && (
        <nav className="tr-pager" aria-label="Pages">
          {page > 1 ? <Link href={listUrl(status, page - 1)}>← Previous</Link> : <span />}
          <span className="tr-muted">Page {page}</span>
          {hasNext ? <Link href={listUrl(status, page + 1)}>Next →</Link> : <span />}
        </nav>
      )}
    </>
  );
}

function pagedQuery(page: number, status: ProductStatus | undefined): string {
  const params = new URLSearchParams({ page: String(page), size: String(PAGE_SIZE) });
  if (status) params.set("status", status);
  return params.toString();
}
