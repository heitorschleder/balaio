# M7 — Sellers See Their Orders Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A seller signed in to the dashboard sees the orders that contain their products, with order status and shipment state.

**Architecture:** The orders service gains `GET /seller/orders`, authenticated with the seller's catalog API key. Orders does not own sellers, so it asks the catalog (`GET /seller/me`) who the key belongs to and caches the answer (Caffeine, 60 s, keyed by the key's SHA-256). A rejected key → 401; catalog unreachable or failing → 503 `catalog-unavailable` with `Retry-After`. The web dashboard's server code calls it with the session's key and joins shipment state from shipping's `GET /orders/{id}/shipments`, which gains `sellerId` so the web can pick the seller's own package.

**Tech Stack:** Spring Boot 3.5 / Java 21 / JdbcClient / Flyway / Caffeine (Boot-managed version); Next.js + TypeScript + `@heitorschleder/trama`; vitest; Playwright.

**Spec:** `docs/superpowers/plans/2026-11-29-roadmap-backlog.md`, item M7 (control repo).

## Global Constraints

- Public text (code, README, ADR, UI copy) in English; `docs/how-it-works.pt-BR.md` in Portuguese.
- Every commit ends with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- Problem types follow `https://balaio.dev/problems/<slug>`; errors are problem+json.
- Catalog down → 503, never 500 (backlog wording).
- `docs/DESIGN-RULES.md` §10 self-review; screenshots at 390 px and 1440 px.

## Review Focus

1. A seller must never see another seller's lines or totals in a mixed-seller order — test `mixedOrderShowsOnlyOwnLines`.
2. A key the catalog rejects after it was cached (revoked) keeps working for at most the TTL — documented in ADR, TTL configurable (`orders.catalog.seller-cache-ttl`).
3. Catalog returning 500 or garbage for `/seller/me` → 503, not 500 — test `catalogErrorIs503`.
4. Malformed key (not `bk_test_` + 32 alphanumerics) → 401 without calling the catalog — test `malformedKeyIsRejectedWithoutCallingCatalog`.
5. Shipping down → the Orders page still lists orders and says shipment state is unavailable — vitest on `shipmentStates` returning `null`, page renders a Notice.

---

### Task 1: Orders — seller authentication through the catalog, cached

**Files:**
- Modify: `services/orders/build.gradle.kts` (add `com.github.ben-manes.caffeine:caffeine`)
- Modify: `services/orders/src/main/java/dev/balaio/orders/OrdersProperties.java` (`Catalog(URI url, Duration sellerCacheTtl)`), `application.yml` (`seller-cache-ttl: ${ORDERS_SELLER_CACHE_TTL:60s}`)
- Modify: `services/orders/src/main/java/dev/balaio/orders/catalog/CatalogClient.java` — `Optional<CatalogSeller> sellerForKey(String apiKey)`
- Create: `.../orders/catalog/CatalogSeller.java` — `record CatalogSeller(UUID id, String slug, String name)`
- Create: `.../orders/seller/SellerKeys.java` (format check + SHA-256), `SellerAuthInterceptor.java`, `CurrentSeller.java` (`ATTRIBUTE = "balaio.seller"`), `SellerWebConfig.java` (`/seller/**`)
- Modify test fake: `services/orders/src/test/java/dev/balaio/orders/FakeCatalog.java` — `/seller/me`: `addSeller(String key, UUID id, String slug, String name)`, `sellerLookups()` counter, `sellerMeFails(int status)`
- Test: `services/orders/src/test/java/dev/balaio/orders/seller/SellerAuthTest.java`

**Interfaces:**
- Produces: request attribute `CurrentSeller.ATTRIBUTE` holding a `CatalogSeller`.

- [ ] Step 1: tests (hit `GET /seller/orders` — returns 404 until Task 2, so assert on status ≠ 401/503 only where needed; simplest: add a temporary assertion target in Task 2 and write these tests together with Task 2's endpoint). Cases:
  - `missingKeyIs401` — no header → 401, `WWW-Authenticate: Bearer`, type `/unauthenticated`.
  - `malformedKeyIsRejectedWithoutCallingCatalog` — `Bearer nope` → 401, `CATALOG.sellerLookups()` unchanged.
  - `keyTheCatalogRejectsIs401` — well-formed unknown key → 401.
  - `catalogDownIs503` — `CATALOG.down(true)` → 503, type `/catalog-unavailable`, `Retry-After: 5`.
  - `catalogErrorIs503` — `/seller/me` answers 500 → 503.
  - `lookupIsCached` — two requests with the same key → `sellerLookups()` grows by 1; then `CATALOG.down(true)` and a third request still 200.
- [ ] Step 2: run `./gradlew :services:orders:test --tests '*SellerAuthTest'` → FAIL.
- [ ] Step 3: implement. Interceptor: header → `SellerKeys.looksValid` → cache `Cache<String hash, CatalogSeller>` (`expireAfterWrite(ttl)`, `maximumSize(10_000)`), loader `catalog.sellerForKey`; empty → `OrdersException.unauthenticated("send your seller API key as 'Authorization: Bearer bk_test_...'")`. Rejections are not cached. CatalogClient: 200 → seller; 401/403 → empty; anything else or `RestClientException` → `catalogUnavailable()`.
- [ ] Step 4: tests pass.
- [ ] Step 5: commit with Task 2.

### Task 2: Orders — `GET /seller/orders`

**Files:**
- Create: `services/orders/src/main/resources/db/migration/V3__order_line_seller_index.sql` — `CREATE INDEX order_line_seller_idx ON order_line (seller_id, order_id);`
- Create: `.../orders/seller/SellerOrderController.java`, `SellerOrders.java` (query), `SellerOrderView.java`
- Test: `services/orders/src/test/java/dev/balaio/orders/seller/SellerOrdersTest.java`

**Interfaces:**
- `GET /seller/orders?status=<OrderStatus>&page=1&size=20` (page ≥ 1, 1 ≤ size ≤ 100, else 422 `validation`).
- Response `{ items: SellerOrderView[], page, size }`, newest first (`created_at DESC, id DESC`).
- `SellerOrderView(UUID id, OrderStatus status, Instant createdAt, String buyerName, Destination destination /* city, state; null for pre-M3 orders */, List<Line> lines /* productId, sku, title, unitPriceMinor, quantity, lineTotalMinor */, long subtotalMinor, String currency)` — only this seller's lines; no buyer email, no street.

- [ ] Step 1: tests:
  - `listsOnlyOrdersWithTheSellersProducts` — seller A and B products; an order with only B's product is absent from A's list.
  - `mixedOrderShowsOnlyOwnLines` — one order with A's (2 × 4590) and B's (1 × 3500) lines → A sees 1 line, `subtotalMinor` 9180; B sees 3500.
  - `newestFirstAndPaged` — 3 orders, `size=2` → 2 items newest first; `page=2` → 1 item.
  - `filtersByStatus` — cancel one order (`POST /orders/{id}/cancel`), `status=CANCELLED` returns only it.
  - `rejectsBadPaging` — `size=101` → 422; `status=NOPE` → 422.
  - `noBuyerEmailOrStreet` — JSON has `buyerName`, `destination.city == "Curitiba"`, `destination.state == "PR"`, no `email`, no `street`.
- [ ] Step 2: run, FAIL.
- [ ] Step 3: implement. Two queries: orders page (`EXISTS (SELECT 1 FROM order_line l WHERE l.order_id = o.id AND l.seller_id = :seller)`, optional status), then the seller's lines for those ids (`order_id IN (:ids) AND seller_id = :seller`).
- [ ] Step 4: `./gradlew :services:orders:test` → all green.
- [ ] Step 5: commit `feat(orders): sellers list their orders`.

### Task 3: Shipping — `sellerId` on an order's shipments

**Files:** `services/shipping/src/main/java/dev/balaio/shipping/tracking/TrackingController.java` (`OrderShipment(String trackingCode, UUID sellerId, String sellerName, String status)`); its existing test asserting `/orders/{id}/shipments`.

- [ ] Step 1: extend the existing test to assert `sellerId`. Step 2: FAIL. Step 3: add field. Step 4: `./gradlew :services:shipping:test` green. Step 5: commit.

### Task 4: Web — data layer

**Files:**
- Modify: `apps/web/lib/types.ts` — `SellerOrder`, `SellerOrderPage`; `OrderShipment.sellerId: string`.
- Modify: `apps/web/lib/seller-api.ts` — `sellerApi(path, options & { service?: "catalog" | "orders" })` (default `catalog`; 401 still signs out).
- Create: `apps/web/lib/order-status.ts` — `ORDER_STATUS: Record<OrderStatus, { label; tone; icon }>` moved from the buyer order page (which then imports it).
- Create: `apps/web/lib/seller-orders.ts` — `shipmentFor(list: OrderShipment[], sellerId: string): OrderShipment | null`; `loadShipmentStates(orderIds: string[], sellerId: string, opts?: { baseUrl?: string }): Promise<Map<string, ShipmentStatus | null> | null>` (only CONFIRMED orders are looked up by the caller; any `ApiError` → `null`).
- Test: `apps/web/lib/seller-orders.test.ts` (plain HTTP server, like `shipping.test.ts`): picks the seller's own shipment by id; no shipment → null; shipping 503 → whole result `null`.

- [ ] Steps: failing test → implement → `npm test` green → commit.

### Task 5: Web — Orders page in the seller dashboard

**Files:**
- Create: `apps/web/app/seller/(app)/orders/page.tsx`, `orders.module.css`
- Modify: `apps/web/app/seller/(app)/NavLinks.tsx` — "Orders" (lucide `ShoppingBag`), active on `/seller/orders`.
- Test: `apps/web/e2e/seller.spec.ts` — new test `seller sees an order for their product`: sandbox seller + product, buyer checks out via storefront API helpers, seller opens Orders and sees the order row with "Awaiting payment" and the subtotal; another seller does not see it.

Page: `PageHeader "Orders"`; status filter links (All + 4 statuses, same pattern as products); table columns: Order (first 8 chars, mono), Placed, Buyer (+ city/UF on wide), Items (`2 × Title` joined, truncated), Subtotal (`tr-num`), Status (`StatusBadge`), Shipment (`STATUS_LABELS` from `lib/tracking.ts`; "—" when not confirmed; "Not created yet" when confirmed with no shipment). Shipping down → `Notice` "Shipment state could not be loaded." above the table. Empty states via `EmptyState` (no orders yet / none with this status / no more orders). Pager like products. Order ids are not links (the buyer page is the buyer's capability).

- [ ] Steps: e2e test written → fails → page → lint, typecheck, vitest, e2e green → screenshots 390/1440 → commit.

### Task 6: Docs

- ADR `docs/adr/0015-seller-orders.md` (auth via catalog with cache and its revocation window; shipment join in the web; why not a Kafka projection of sellers).
- README: API table row, "Tests" paragraph, Run-locally note; `docs/how-it-works.pt-BR.md` section.
- Commit.
