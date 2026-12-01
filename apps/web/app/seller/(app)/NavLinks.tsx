"use client";

import { NavItem } from "@heitorschleder/trama";
import { Package, Store } from "lucide-react";
import Link from "next/link";
import { usePathname } from "next/navigation";

/** The seller dashboard's sections. Products covers the list, a product and the new-product form. */
export function NavLinks() {
  const pathname = usePathname();
  return (
    <ul>
      <li>
        <NavItem href="/seller/products" label="Products" icon={Package} active={pathname.startsWith("/seller/products")} linkAs={Link} />
      </li>
      <li>
        <NavItem href="/" label="Storefront" icon={Store} linkAs={Link} />
      </li>
    </ul>
  );
}
