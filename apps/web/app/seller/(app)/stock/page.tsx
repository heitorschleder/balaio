import Link from "next/link";
import { EmptyState, Notice, PageHeader, StatCard, StatusBadge } from "@heitorschleder/trama";
import { Boxes, CircleAlert, Clock, PackageCheck, PackagePlus, PackageSearch } from "lucide-react";
import { ApiError } from "@/lib/http";
import { sellerApi } from "@/lib/seller-api";
import type { SellerStockPage, SellerStockSummary } from "@/lib/types";
import list from "../products/products.module.css";
import { STATUS_LABELS } from "../products/status";
import styles from "./stock.module.css";

export const metadata = { title: "Stock" };

const PAGE_SIZE = 20;

type Props = { searchParams: Promise<{ page?: string }> };

function listUrl(page: number): string {
  return page > 1 ? `/seller/stock?page=${page}` : "/seller/stock";
}

/** The counts for the summary row, or null when they fail: the row says so and the list still renders. */
async function loadSummary(): Promise<SellerStockSummary | null> {
  try {
    return (await sellerApi<SellerStockSummary>("/seller/stock/summary", { service: "orders" })).data;
  } catch (error) {
    if (!(error instanceof ApiError)) throw error;
    console.error("stock summary unavailable:", error.message);
    return null;
  }
}

export default async function SellerStockPage({ searchParams }: Props) {
  const requested = Number((await searchParams).page);
  const page = Number.isInteger(requested) && requested >= 1 ? requested : 1;
  const [{ data }, summary] = await Promise.all([
    sellerApi<SellerStockPage>(`/seller/stock?page=${page}&size=${PAGE_SIZE}`, { service: "orders" }),
    loadSummary(),
  ]);
  const items = data.items;
  // The catalog returns no total: a full page may have a next one (which can turn out empty).
  const hasNext = items.length === PAGE_SIZE;

  return (
    <>
      <PageHeader title="Stock" description="Units you hold for each product. Shoppers can buy what is available." />

      {summary ? (
        <div className={`tr-stat-row ${styles.summary}`}>
          <StatCard label="Products" value={summary.products} icon={Boxes} />
          <StatCard label="Active, out of stock" value={summary.outOfStock} icon={CircleAlert} />
          <StatCard label="Units available" value={summary.unitsAvailable} icon={PackageCheck} />
          <StatCard label="Units reserved" value={summary.unitsReserved} icon={Clock} />
        </div>
      ) : (
        <div className={styles.summary}>
          <Notice tone="error">Your stock totals could not be loaded. The list below is still current.</Notice>
        </div>
      )}

      {items.length === 0 ? (
        page > 1 ? (
          <EmptyState icon={PackageSearch} title="No more products">
            <Link href={listUrl(1)}>Go back to the first page</Link>.
          </EmptyState>
        ) : (
          <EmptyState icon={PackagePlus} title="No products to stock yet">
            <Link href="/seller/products/new">Create a product</Link>, then come back to receive its first units.
          </EmptyState>
        )
      ) : (
        <div className="tr-table-wrap">
          <table className="tr-table">
            <thead>
              <tr>
                <th scope="col" className={list.wide}>
                  SKU
                </th>
                <th scope="col">Product</th>
                <th scope="col" className={list.wide}>
                  Status
                </th>
                <th scope="col" className={`tr-num ${list.wide}`}>
                  On hand
                </th>
                <th scope="col" className={`tr-num ${list.wide}`}>
                  Reserved
                </th>
                <th scope="col" className="tr-num">
                  Available
                </th>
              </tr>
            </thead>
            <tbody>
              {items.map((item) => {
                const status = STATUS_LABELS[item.status];
                const outOfStock = item.status === "ACTIVE" && item.available === 0;
                return (
                  <tr key={item.productId}>
                    <td className={`tr-mono nowrap ${list.wide}`}>{item.sku}</td>
                    <td className={`tr-truncate ${list.title}`}>
                      <Link href={`/seller/stock/${item.productId}`} title={item.title}>
                        {item.title}
                      </Link>
                    </td>
                    <td className={list.wide}>
                      <StatusBadge label={status.label} tone={status.tone} icon={status.icon} />
                    </td>
                    <td className={`tr-num ${list.wide}`}>{item.onHand}</td>
                    <td className={`tr-num ${list.wide}`}>{item.reserved}</td>
                    <td className="tr-num">
                      <div className={styles.availableCell}>
                        {outOfStock && <StatusBadge label="Out of stock" tone="danger" icon={CircleAlert} />}
                        <span>{item.available}</span>
                      </div>
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      )}

      {(page > 1 || hasNext) && (
        <nav className="tr-pager" aria-label="Pages">
          {page > 1 ? <Link href={listUrl(page - 1)}>← Previous</Link> : <span />}
          <span className="tr-muted">Page {page}</span>
          {hasNext ? <Link href={listUrl(page + 1)}>Next →</Link> : <span />}
        </nav>
      )}
    </>
  );
}
