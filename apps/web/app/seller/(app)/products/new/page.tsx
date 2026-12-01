import Link from "next/link";
import { PageHeader } from "@heitorschleder/trama";
import { categories } from "@/lib/catalog";
import { ProductForm } from "../ProductForm";

export const metadata = { title: "New product" };

export default async function NewProductPage() {
  return (
    <>
      <PageHeader title="New product" linkAs={Link} back={{ href: "/seller/products", label: "Products" }} />
      <ProductForm
        mode="create"
        categories={await categories()}
        initial={{ sku: "", title: "", description: "", categorySlug: "", price: "", status: "DRAFT" }}
      />
    </>
  );
}
