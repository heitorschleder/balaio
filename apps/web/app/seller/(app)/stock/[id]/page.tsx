import Link from "next/link";
import { notFound } from "next/navigation";
import { EmptyState, PageHeader, StatCard, StatusBadge } from "@heitorschleder/trama";
import { Clock, History, PackageCheck, ShoppingBag, Warehouse } from "lucide-react";
import { formatDateTime } from "@/lib/dates";
import { ApiError } from "@/lib/http";
import { idSegment } from "@/lib/ids";
import { sellerApi } from "@/lib/seller-api";
import { movementText, newAdjustmentKey } from "@/lib/stock";
import type { SellerStockDetail, StockMovement } from "@/lib/types";
import list from "../../products/products.module.css";
import { STATUS_LABELS } from "../../products/status";
import { AdjustForm } from "../AdjustForm";
import styles from "../stock.module.css";

type Props = { params: Promise<{ id: string }> };

async function load(id: string): Promise<SellerStockDetail> {
  try {
    return (await sellerApi<SellerStockDetail>(`/seller/stock/${idSegment(id)}`, { service: "orders" })).data;
  } catch (error) {
    if (error instanceof ApiError && (error.status === 404 || error.status === 400)) notFound();
    throw error;
  }
}

export async function generateMetadata({ params }: Props) {
  return { title: `Stock · ${(await load((await params).id)).title}` };
}

function change(movement: StockMovement): string {
  if (movement.delta > 0) return `+${movement.delta}`;
  if (movement.delta < 0) return `−${-movement.delta}`;
  return "0";
}

export default async function ProductStockPage({ params }: Props) {
  const { id } = await params;
  const stock = await load(id);
  const status = STATUS_LABELS[stock.status];

  return (
    <>
      <PageHeader
        title={stock.title}
        badge={<StatusBadge label={status.label} tone={status.tone} icon={status.icon} />}
        description={
          <>
            <span className="tr-mono">{stock.sku}</span> · <Link href={`/seller/products/${stock.productId}`}>Edit product</Link>
          </>
        }
        linkAs={Link}
        back={{ href: "/seller/stock", label: "Stock" }}
      />

      <div className={`tr-stat-row ${styles.summary}`}>
        <StatCard label="On hand" value={stock.onHand} icon={Warehouse} />
        <StatCard label="Reserved" value={stock.reserved} icon={Clock} />
        <StatCard label="Available" value={stock.available} icon={PackageCheck} />
        <StatCard label="Sold" value={stock.sold} icon={ShoppingBag} />
      </div>

      <div className={styles.columns}>
        <section className="tr-section" aria-labelledby="adjust-heading">
          <h2 id="adjust-heading">Adjust stock</h2>
          <AdjustForm productId={stock.productId} initialKey={newAdjustmentKey()} />
        </section>

        <section className="tr-section" aria-labelledby="history-heading">
          <h2 id="history-heading">History</h2>
          {stock.movements.length === 0 ? (
            <EmptyState icon={History} title="No stock changes yet">
              Receive the first units to put this product on sale. Every change, by you or by an order, is listed here.
            </EmptyState>
          ) : (
            <div className="tr-table-wrap">
              <table className="tr-table">
                <thead>
                  <tr>
                    <th scope="col">When</th>
                    <th scope="col">What</th>
                    <th scope="col" className="tr-num">
                      Change
                    </th>
                    <th scope="col" className={`tr-num ${list.wide}`}>
                      Available after
                    </th>
                  </tr>
                </thead>
                <tbody>
                  {stock.movements.map((movement) => {
                    const text = movementText(movement);
                    return (
                      <tr key={movement.id}>
                        <td className="tr-muted nowrap">{formatDateTime(movement.createdAt)}</td>
                        <td className={styles.what}>
                          <div>{text.label}</div>
                          {text.detail && <div className="tr-muted">{text.detail}</div>}
                          {movement.orderId && (
                            <div className="tr-muted">
                              Order <span className="tr-mono" title={movement.orderId}>{movement.orderId.slice(0, 8)}</span>
                            </div>
                          )}
                        </td>
                        <td className={`tr-num nowrap ${movement.delta > 0 ? styles.positive : ""}`}>{change(movement)}</td>
                        <td className={`tr-num ${list.wide}`}>{movement.availableAfter}</td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
          )}
          {stock.movements.length >= 50 && <p className="tr-muted">Showing the latest 50 changes.</p>}
        </section>
      </div>
    </>
  );
}
