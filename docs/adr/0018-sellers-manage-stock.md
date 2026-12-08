# 0018 - Sellers manage their stock: ownership asked of the catalog with the seller's key

- Status: proposed
- Date: 2026-12-08

## Context and problem

Stock lives in the orders service (ADR 0007) and changed only through `/admin/stock/*` with the
operator token. A seller could create products in the dashboard but had to ask an operator to put
units on sale. Orders knows which seller sold an order line (copied at checkout), but not which
seller owns a product that has never sold, and the stock tables carry only `product_id`.

## Decision

- **Seller stock endpoints in orders, under `/seller/stock`,** behind the same interceptor as
  `/seller/orders` (ADR 0015): the list (`GET /seller/stock`), totals (`GET /seller/stock/summary`),
  one product with its latest 50 ledger lines (`GET /seller/stock/{productId}`) and adjustments
  (`POST /seller/stock/{productId}/adjustments`, `{"delta": ±n, "reason"}`).
- **Ownership is the catalog's answer, asked with the seller's own key.** The interceptor keeps the
  bearer key as a request attribute for that request only. Orders calls the catalog's seller API with
  it: `GET /seller/products?page&size` for the list and `GET /seller/products/{id}` before reading or
  adjusting one product. The catalog answers 404 for another seller's product, and orders passes that
  on as `404 not-found` before touching stock. Drafts and archived products count, so a seller can
  stock a product before putting it on sale.
- **Adjustments reuse the operator path.** The same conditional `UPDATE` (a write-off can never take
  `available` below zero or touch reserved units: `409 insufficient-stock`), the same ledger, the same
  idempotency store. `Idempotency-Key` is required. Its scope is `seller-stock:<sellerId>`, so two
  sellers who happen to pick the same key do not collide.
- **The ledger records who adjusted.** `stock_movement.actor` is `SELLER` or `OPERATOR` for changes
  made by hand, null for those an order made. The dashboard's history shows "by you" or "by a Balaio
  operator".
- **On hand = available + reserved.** That is what the seller physically holds. Sold units have left.
- **The summary walks the catalog's pages** (100 per call, at most 20 calls), because only the catalog
  knows the full product list. "Out of stock" counts active products with no unit available.
- **The web app keys each adjustment on the server.** The product stock page mints a key when it
  renders. The key changes only after an adjustment went through, so a double click or a retry after
  a timeout applies once.

## Consequences

- Every stock page costs one or two catalog calls. The seller lookup is cached (ADR 0015); product
  ownership is not, because it is cheap and the catalog is on the same network.
- A seller with more than 2 000 products would see a summary over the first 2 000. The sandbox has a
  handful; past that, stock should carry `seller_id` (below).
- With the catalog down, the stock pages answer 503 even for a cached seller, unlike the order list.
  Ownership cannot be checked without it, and refusing is safer than guessing.

## Alternatives considered

- **Copy `seller_id` onto stock rows (from catalog product events).** Faster lists and a summary in one
  query, but a second source of truth for ownership, and a new product would not be adjustable until
  its event arrived.
- **Check ownership through the public `GET /products/{id}`.** It names the seller, but only for active
  products: drafts could not be stocked before going on sale.
- **Let the web app fetch the catalog list and send product ids to orders.** Orders would still have to
  check each id belongs to the caller, so the catalog call moves but does not go away.
