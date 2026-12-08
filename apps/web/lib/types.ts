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

/** A product photo the catalog serves under /media/ (proxied by app/media). */
export interface ProductImage {
  url: string;
  alt: string;
}

export interface SearchItem {
  id: string;
  title: string;
  priceMinor: number;
  currency: string;
  category: Category;
  seller: SellerSummary;
  /** The main photo, or null when the product has none. */
  image: ProductImage | null;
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
  /** In display order; empty when the seller has added none. */
  images: ProductImage[];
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

/** GET /seller/products/summary: the seller's products by status. */
export interface SellerProductSummary {
  active: number;
  draft: number;
  archived: number;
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
  /** Refunded of the whole order's payment (not only this seller's part); absent when nothing. */
  refundedMinor?: number;
  currency: string;
}

export type OrderStatus = "AWAITING_PAYMENT" | "PAYMENT_PENDING" | "CONFIRMED" | "CANCELLED" | "REFUNDED";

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
  /** What Vintém refunded of the payment; absent when nothing. A partial refund leaves the order CONFIRMED. */
  refundedMinor?: number;
  currency: string;
  expiresAt?: string;
  declineReason?: string;
  cancelReason?: string;
  payment?: OrderPayment;
  /** Absent only on orders placed before addresses were required. */
  shippingAddress?: DeliveryAddress;
  /** One per seller package; only on confirmed or refunded orders, and only when invoicing is on (ADR 0016). */
  invoices?: OrderInvoice[];
  createdAt: string;
}

/**
 * PENDING until the orders service has an answer from Talão. After a full refund an AUTHORIZED invoice becomes
 * CANCELLED, or RETURN_REQUIRED when Talão no longer cancels it (ADR 0017).
 */
export type InvoiceStatus = "PENDING" | "AUTHORIZED" | "REJECTED" | "FAILED" | "SKIPPED" | "CANCELLED" | "RETURN_REQUIRED";

/** A seller package's invoice, issued in the seller's name by Talão's sandbox. */
export interface OrderInvoice {
  sellerId: string;
  sellerName: string;
  status: InvoiceStatus;
  /** series, number and accessKey once Talão numbered it. */
  series?: number;
  number?: number;
  accessKey?: string;
  /** REJECTED "<code>: <text>", FAILED and RETURN_REQUIRED Talão's detail, SKIPPED NO_TAX_ID | SELLER_NOT_SET_UP | NO_NCM. */
  reason?: string;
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

/** The address as the orders service stores it: CEP as 8 digits, recipient defaulted to the buyer. */
export interface DeliveryAddress extends ShippingAddress {
  recipient: string;
}

/** A seller package's status in the shipping service (ADR 0009); CANCELLED when refunded before pickup (ADR 0017). */
export type ShipmentStatus = "READY_FOR_PICKUP" | "ASSIGNED" | "PICKED_UP" | "DELIVERED" | "DELIVERY_FAILED" | "CANCELLED";

/** GET /orders/{id}/shipments in the shipping service. */
export interface OrderShipment {
  trackingCode: string;
  sellerId: string;
  sellerName: string;
  status: ShipmentStatus;
  /** The order was refunded after the package left the seller. */
  returnToSeller?: boolean;
}

/** A GPS point the courier app recorded (sandbox GPS). */
export interface TrackingPosition {
  lat: number;
  lng: number;
  accuracyM?: number;
  recordedAt: string;
}

/** GET /tracking/{code}: the public view of one package. No street, number or recipient. */
export interface TrackingView {
  trackingCode: string;
  status: ShipmentStatus;
  sellerName: string;
  destination: { city: string; state: string };
  items: { title: string; quantity: number }[];
  timeline: { status: ShipmentStatus; note?: string; at: string }[];
  /** Only while the package is PICKED_UP. */
  currentPosition?: TrackingPosition;
  /** True when the order was refunded after the package left the seller; absent otherwise. */
  returnToSeller?: boolean;
  updatedAt: string;
}

/** One order in GET /seller/orders (orders service): only the signed-in seller's lines. */
export interface SellerOrder {
  id: string;
  status: OrderStatus;
  createdAt: string;
  buyerName: string;
  /** Absent for orders placed before addresses existed. */
  destination?: { city: string; state: string };
  lines: { productId: string; sku: string; title: string; unitPriceMinor: number; quantity: number; lineTotalMinor: number }[];
  subtotalMinor: number;
  /** Refunded of the whole order's payment (not only this seller's part); absent when nothing. */
  refundedMinor?: number;
  currency: string;
}

export interface SellerOrderPage {
  items: SellerOrder[];
  page: number;
  size: number;
}

/** A buyer account as the orders service returns it (ADR 0019). */
export interface BuyerProfile {
  id: string;
  name: string;
  email: string;
  /** The CPF and address of the buyer's newest order; null before the first order or right after sign-in. */
  checkoutDefaults: { taxId?: string; shippingAddress?: ShippingAddress } | null;
}

export interface BuyerSession {
  token: string;
  supportPass: string;
  expiresAt: string;
  buyer: BuyerProfile;
}

/** One row of "My orders". */
export interface BuyerOrderSummary {
  id: string;
  status: OrderStatus;
  totalMinor: number;
  refundedMinor?: number;
  currency: string;
  createdAt: string;
  itemCount: number;
  firstItemTitle?: string;
}

/** One line of the stock ledger (orders service). `delta` is the change to available units. */
export interface StockMovement {
  id: number;
  kind: "SET" | "ADJUSTED" | "RESERVED" | "RELEASED" | "SOLD" | "RETURNED";
  delta: number;
  availableAfter: number;
  orderId?: string;
  reason?: string;
  /** Set only for changes made by hand. */
  actor?: "OPERATOR" | "SELLER";
  createdAt: string;
}

/** A seller's product with its stock. `onHand` = `available` + `reserved`. */
export interface SellerStockItem {
  productId: string;
  sku: string;
  title: string;
  status: ProductStatus;
  onHand: number;
  reserved: number;
  available: number;
  sold: number;
}

export interface SellerStockPage {
  items: SellerStockItem[];
  page: number;
  size: number;
}

export interface SellerStockSummary {
  products: number;
  /** Active products with no unit available. */
  outOfStock: number;
  unitsAvailable: number;
  unitsReserved: number;
}

export interface SellerStockDetail extends SellerStockItem {
  movements: StockMovement[];
}
