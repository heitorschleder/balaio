"use client";

import { NavItem } from "@heitorschleder/trama";
import { Package, Store } from "lucide-react";
import Link from "next/link";
import { usePathname } from "next/navigation";

/**
 * The seller dashboard's sections. Products covers the list, a product and the new-product form;
 * Store page opens the seller's public page in the storefront.
 */
export function NavLinks({ storeHref }: { storeHref: string | null }) {
  const pathname = usePathname();
  return (
    <ul>
      <li>
        <NavItem href="/seller/products" label="Products" icon={Package} active={pathname.startsWith("/seller/products")} linkAs={Link} />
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
