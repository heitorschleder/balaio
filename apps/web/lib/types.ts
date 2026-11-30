/** API shapes, mirroring the Java records in services/catalog and services/orders. Amounts in centavos. */

export interface Category {
  slug: string;
  name: string;
}

export interface SellerSummary {
  id: string;
  slug: string;
  name: string;
}

export interface SearchItem {
  id: string;
  title: string;
  priceMinor: number;
  currency: string;
  category: Category;
  seller: SellerSummary;
}

export interface FacetValue {
  slug: string;
  name: string;
  count: number;
}

export interface SearchResult {
  items: SearchItem[];
  total: number;
  page: number;
  size: number;
  facets: { categories: FacetValue[]; sellers: FacetValue[] };
}

export interface PublicProduct {
  id: string;
  sku: string;
  title: string;
  description: string;
  category: Category;
  priceMinor: number;
  currency: string;
  seller: SellerSummary;
  updatedAt: string;
}

/** GET /sellers/{slug} and GET /seller/me. */
export interface SellerView {
  id: string;
  slug: string;
  name: string;
  activeProducts: number;
}

export type ProductStatus = "DRAFT" | "ACTIVE" | "ARCHIVED";

/** A product as the seller API returns it; `version` is the ETag. */
export interface SellerProduct {
  id: string;
  sellerId: string;
  sku: string;
  title: string;
  description: string;
  categorySlug: string;
  priceMinor: number;
  currency: string;
  status: ProductStatus;
  version: number;
  createdAt: string;
  updatedAt: string;
}

export interface SellerProductPage {
  items: SellerProduct[];
  page: number;
  size: number;
}

/** Body of POST and PUT /seller/products. The SKU is sent on create only. */
export interface ProductRequest {
  sku?: string;
  title: string;
  description: string;
  categorySlug: string;
  priceMinor: number;
  currency: "BRL";
  status: ProductStatus;
}

export interface CartLine {
  productId: string;
  quantity: number;
  available: boolean;
  title?: string;
  sellerName?: string;
  unitPriceMinor?: number;
  lineTotalMinor?: number;
}

export interface CartView {
  id: string;
  status: string;
  orderId?: string;
  items: CartLine[];
  subtotalMinor: number;
  currency: string;
}

export type OrderStatus = "AWAITING_PAYMENT" | "PAYMENT_PENDING" | "CONFIRMED" | "CANCELLED";

export interface OrderLine {
  productId: string;
  sku: string;
  title: string;
  sellerName: string;
  unitPriceMinor: number;
  quantity: number;
  lineTotalMinor: number;
}

export interface OrderPayment {
  id: string;
  method: "CARD" | "PIX";
  status: string;
  declineReason?: string;
  pix?: { copyPaste: string; expiresAt: string };
}

export interface OrderView {
  id: string;
  status: OrderStatus;
  buyer: { name: string; email: string };
  lines: OrderLine[];
  totalMinor: number;
  currency: string;
  expiresAt?: string;
  declineReason?: string;
  cancelReason?: string;
  payment?: OrderPayment;
  createdAt: string;
}

/** Where the order ships. The orders service requires it at checkout; the recipient defaults to the buyer. */
export interface ShippingAddress {
  postalCode: string;
  street: string;
  number: string;
  complement?: string;
  district: string;
  city: string;
  state: string;
}
