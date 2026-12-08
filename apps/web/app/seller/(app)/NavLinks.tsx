"use client";

import { NavItem } from "@heitorschleder/trama";
import { Boxes, Package, ShoppingBag, Store } from "lucide-react";
import Link from "next/link";
import { usePathname } from "next/navigation";

/**
 * The seller dashboard's sections. Products covers the list, a product and the new-product form;
 * Stock lists units per product and opens a product's adjustments and history; Orders lists the orders holding the seller's products; Store page opens the seller's public page in
 * the storefront.
 */
export function NavLinks({ storeHref }: { storeHref: string | null }) {
  const pathname = usePathname();
  return (
    <ul>
      <li>
        <NavItem href="/seller/products" label="Products" icon={Package} active={pathname.startsWith("/seller/products")} linkAs={Link} />
      </li>
      <li>
        <NavItem href="/seller/stock" label="Stock" icon={Boxes} active={pathname.startsWith("/seller/stock")} linkAs={Link} />
      </li>
      <li>
        <NavItem href="/seller/orders" label="Orders" icon={ShoppingBag} active={pathname.startsWith("/seller/orders")} linkAs={Link} />
      </li>
      {storeHref && (
        <li>
          {/* A plain link: a full page load into the shop, so the shop's support chat never comes back
              into the dashboard on Back (ADR 0014). */}
          <NavItem href={storeHref} label="Store page" icon={Store} />
        </li>
      )}
    </ul>
  );
}
