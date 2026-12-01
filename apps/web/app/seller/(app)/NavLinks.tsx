"use client";

import { NavItem } from "@heitorschleder/trama";
import { Package, ShoppingBag, Store } from "lucide-react";
import Link from "next/link";
import { usePathname } from "next/navigation";

/**
 * The seller dashboard's sections. Products covers the list, a product and the new-product form;
 * Orders lists the orders holding the seller's products; Store page opens the seller's public page in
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
        <NavItem href="/seller/orders" label="Orders" icon={ShoppingBag} active={pathname.startsWith("/seller/orders")} linkAs={Link} />
      </li>
      {storeHref && (
        <li>
          <NavItem href={storeHref} label="Store page" icon={Store} linkAs={Link} />
        </li>
      )}
    </ul>
  );
}
