# E4 — Sellers manage their stock — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A Balaio seller sees and adjusts the stock of their own products: seller-authenticated stock endpoints in the orders service and a Stock page in the seller dashboard (current/reserved/available per product, adjust with a reason, history from the stock ledger).

**Architecture:** Stock stays in orders (ADR 0007); products and their owner stay in the catalog. Orders proves a product belongs to the caller by asking the catalog's seller API **with the caller's own key** (`GET /seller/products/{id}`, `GET /seller/products`), so drafts and archived products count and nothing about ownership is copied into orders. Adjustments reuse `StockRepository.adjust` (conditional update, cannot oversell or write off reserved units) and the idempotency store, scoped per seller. A new `actor` column on `stock_movement` tells the seller's own adjustments apart from the operator's.

**Tech Stack:** Spring Boot 3 / Java 21, Postgres 16 + Flyway, JdbcClient, Testcontainers; Next.js 16 (app router, server actions), `@heitorschleder/trama`, lucide-react, Vitest, Playwright.

**Spec:** `docs/superpowers/plans/2026-11-29-roadmap-backlog.md` item E4; `docs/DESIGN-RULES.md`.

## Global Constraints

- Every commit ends with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- Public text in English. No brand of reference companies.
- Design rules §10 + "Visual richness": icons next to labels, figures from real API data only, screenshots at 390 and 1440 px.
- Node 22 for `apps/web` (`.nvmrc`).
- Integer units; a write-off never makes `available` negative and never touches reserved units.

## Review Focus

1. Seller A asks for / adjusts seller B's product → 404, nothing written (test in Task 3).
2. Double-submit of the same adjustment (same Idempotency-Key) → one movement (test in Task 3).
3. Parallel write-offs on one product → never below zero, the losers get 409 (test in Task 3).
4. Catalog down while a seller opens Stock → 503 catalog-unavailable, the page shows an error, not a crash (Task 3 test; web error boundary exists).
5. Product with no stock record yet (new draft) → zeros and an empty history, adjustable (receive) from there (Task 3 test).

---

### Task 1: Ledger actor + catalog seller-products client

**Files:**
- Create: `services/orders/src/main/resources/db/migration/V6__stock_movement_actor.sql`
- Modify: `inventory/StockRepository.java`, `inventory/StockMovement.java`, `inventory/StockLedgerController.java`, `inventory/StockController.java`
- Create: `catalog/CatalogSellerProduct.java`; Modify: `catalog/CatalogClient.java`
- Modify (test): `FakeCatalog.java`; Test: `inventory/StockLedgerTest.java`, `catalog/CatalogSellerProductsTest.java`

**Interfaces (produces):**
- SQL: `ALTER TABLE stock_movement ADD COLUMN actor TEXT CHECK (actor IN ('OPERATOR', 'SELLER'))`; null for checkout/release/sold/returned movements.
- `enum StockActor { OPERATOR, SELLER }` (public, `inventory`).
- `StockRepository.adjust(UUID productId, int delta, String reason, StockActor actor): OptionalInt`; `set(...)` records `OPERATOR`.
- `StockMovement` gains `String actor` (after `reason`, NON_NULL).
- `StockRepository.levels(Collection<UUID> productIds): Map<UUID, StockLevels>`; `public record StockLevels(int available, int reserved, int sold)`; products with no row are absent from the map. One query (stock LEFT JOIN aggregated reservation).
- `record CatalogSellerProduct(UUID id, String sku, String title, String status)`.
- `CatalogClient.sellerProducts(String apiKey, int page, int size): List<CatalogSellerProduct>` (catalog `GET /seller/products?page&size`, body `{items}`); `CatalogClient.sellerProduct(String apiKey, UUID id): Optional<CatalogSellerProduct>` (404 → empty). 401/403 → `OrdersException.unauthenticated`; other non-2xx or I/O → `catalogUnavailable()`.
- FakeCatalog: products get a `status` (default `ACTIVE`), `addFor(Seller seller, String title, String status)`; serves `/seller/products` and `/seller/products/{id}` only for the key's seller's products (others 404), honours `down`.

- [ ] Step 1: Tests — `StockLedgerTest.adjustmentsRecordTheOperator` (admin adjustment → newest movement `actor == "OPERATOR"`, RESERVED movement has no `actor`); `CatalogSellerProductsTest`: `listsOnlyTheKeysProducts`, `anotherSellersProductIsEmpty`, `draftIsFound`, `catalogDownThrowsCatalogUnavailable`.
- [ ] Step 2: Run `./gradlew :services:orders:test --tests '*StockLedgerTest' --tests '*CatalogSellerProductsTest'` → FAIL.
- [ ] Step 3: Implement the interfaces above.
- [ ] Step 4: Same command → PASS; full `:services:orders:test` green.
- [ ] Step 5: Commit `orders: stock movements record who adjusted; catalog seller products client`.

### Task 2: Seller key on the request

**Files:** Modify `seller/CurrentSeller.java`, `seller/SellerAuthInterceptor.java`.

**Produces:** `CurrentSeller.API_KEY = "balaio.seller.key"` request attribute holding the bearer key (lives only for the request; used to forward to the catalog).

Folded into Task 3 (no behaviour of its own to test; Task 3's tests prove it).

### Task 3: Seller stock API

**Files:**
- Create: `seller/SellerStockController.java`, `seller/SellerStock.java` (service), `seller/SellerStockView.java`
- Create: `inventory/StockAdjustment.java` (public record shared with `StockLedgerController`, replaces its private `AdjustmentRequest`)
- Test: `seller/SellerStockTest.java`, `seller/SellerStockConcurrencyTest.java`

**Interfaces:**
- `public record StockAdjustment(@NotNull @Min(-100_000) @Max(100_000) Integer delta, @NotBlank @Size(max = 200) String reason)`; delta 0 → 422 validation (as today).
- `SellerStockView.Item(UUID productId, String sku, String title, String status, int onHand, int reserved, int available, int sold)` with `onHand = available + reserved`.
- `SellerStockView.Page(List<Item> items, int page, int size)`.
- `SellerStockView.Summary(int products, int outOfStock, int unitsAvailable, int unitsReserved)` — `outOfStock` counts `ACTIVE` products with `available == 0`.
- `SellerStockView.Detail(UUID productId, String sku, String title, String status, int onHand, int reserved, int available, int sold, List<StockMovement> movements)`.
- Endpoints (all under the existing `/seller/**` interceptor):
  - `GET /seller/stock?page=1&size=20` → `Page` (page/size rules as `SellerOrders`: size 1–100).
  - `GET /seller/stock/summary` → `Summary`; walks catalog pages of 100, at most 20 pages (2 000 products), documented in the Javadoc.
  - `GET /seller/stock/{productId}` → `Detail`; not the seller's → 404 `not-found`; no stock record → zeros, `movements: []`.
  - `POST /seller/stock/{productId}/adjustments` + `Idempotency-Key` (required, the starter rejects a missing one) + `StockAdjustment` → 201 `Detail`. Idempotency scope `"seller-stock:" + sellerId`; fingerprint `"POST /seller/stock/" + productId + "/adjustments"` + body. Too large a write-off → 409 `insufficient-stock` (key left unused). Actor `SELLER`.

- [ ] Step 1: Tests in `SellerStockTest`:
  - `listShowsOwnProductsWithLevels` — two products of seller A (one stocked 10 with a checkout of 3, one draft never stocked), one of seller B → A's list has 2 items: `onHand 10, reserved 3, available 7` and zeros for the draft.
  - `summaryCountsOutOfStockActiveOnly` — active stocked 0 + draft stocked 0 + active 5 → `products 3, outOfStock 1, unitsAvailable 5`.
  - `detailOfAnotherSellersProductIs404` and `adjustingAnotherSellersProductIs404AndWritesNothing`.
  - `receiveThenWriteOff` — +5 "delivery from roaster" on an unstocked draft → 201, `available 5`; −2 "damaged in transit" → `available 3`; detail movements newest first: `ADJUSTED -2 3` reason "damaged in transit" actor `SELLER`.
  - `sameKeyAppliesOnce` — same key twice → both 201, one movement; same key different delta → 409 `idempotency-conflict`.
  - `writeOffBeyondAvailableIs409` — available 2, reserved 3, delta −3 → 409 `insufficient-stock`, available still 2.
  - `catalogDownIs503` — seller cached by a previous call, `CATALOG.down(true)`, `GET /seller/stock` → 503 `catalog-unavailable`.
  - `SellerStockConcurrencyTest.parallelWriteOffsNeverGoNegative` — available 10, 10 threads each −3 with distinct keys → exactly 3 × 201, 7 × 409, available 1.
- [ ] Step 2: Run them → FAIL (404 on `/seller/stock`).
- [ ] Step 3: Implement; `StockLedgerController` switches to `StockAdjustment` and `StockActor.OPERATOR`.
- [ ] Step 4: Full `./gradlew :services:orders:test` → PASS.
- [ ] Step 5: Commit `orders: seller stock API (list, summary, detail, adjustments)`.

### Task 4: Web — Stock page and product stock page

**Files:**
- Modify: `apps/web/lib/types.ts` (types mirroring Task 3 views and `StockMovement` with `actor?`)
- Create: `apps/web/lib/stock.ts` + `stock.test.ts`
- Modify: `apps/web/app/seller/(app)/NavLinks.tsx` (Stock, icon `Boxes`, between Products and Orders)
- Create: `apps/web/app/seller/(app)/stock/page.tsx`, `stock/[id]/page.tsx`, `stock/AdjustForm.tsx` (client), `stock/actions.ts` + `actions.test.ts`, `stock/stock.module.css`
- Modify: product edit page links "Stock" for that product.

**Interfaces:**
- `parseAdjustment(form: FormData): { ok: true; body: { delta: number; reason: string } } | { ok: false; errors: Partial<Record<"direction" | "quantity" | "reason", string>> }` — `direction` is `receive` | `write-off`, `quantity` whole number 1–100 000, reason 1–200 chars after trim.
- `movementText(m: StockMovement): { label: string; detail: string | null }` — `SET` "Stock set", `ADJUSTED` "Received"/"Written off" by sign, `RESERVED` "Reserved by an order", `RELEASED` "Released (order not paid)", `SOLD` "Sold", `RETURNED` "Returned to stock"; detail = reason, plus "by you" (SELLER) or "by a Balaio operator" (OPERATOR).
- `newAdjustmentKey(): string` → `stock-${crypto.randomUUID()}`.
- `adjustStock(productId: string, previous: AdjustState, form: FormData): Promise<AdjustState>`; `AdjustState = { status: "idle" | "error" | "done"; message: string; key: string; errors; values }`. Success → new key, message "Received 5 units." / "Wrote off 2 units.", `revalidatePath` both stock pages. API error → keep key (refused writes leave it unused; a timeout retried with the same key applies once).
- Stock list: `StatCard`s Products / Out of stock / Units available / Units reserved from `/seller/stock/summary` (Notice on failure, list still renders); table SKU · Product (link) · Status · On hand · Reserved · Available (an "Out of stock" `StatusBadge` when 0 and ACTIVE); pager like Orders; `EmptyState` "No products to stock yet" linking to New product.
- Product stock page: `PageHeader` with back to Stock; stat row On hand / Reserved / Available / Sold; `AdjustForm` (Receive / Write off radio with icons, quantity, reason, submit); history table When · Change (`+5`/`−2`, tr-num) · Available after · What (label, detail, order short id). Empty history → `EmptyState`.

- [ ] Step 1: Vitest: `stock.test.ts` (parse: receive 5 → +5; write-off 2 → −2; 0, 1.5, 100001, blank reason, 201 chars rejected; movementText each kind and actor), `actions.test.ts` (success rotates key and revalidates; 409 keeps key and shows the problem message; invalid form never calls the API).
- [ ] Step 2: `npm test` → FAIL.
- [ ] Step 3: Implement lib, actions, pages.
- [ ] Step 4: `npm test && npm run typecheck && npm run lint && npm run build` → PASS.
- [ ] Step 5: Commit `web: seller Stock page with adjustments and ledger history`.

### Task 5: E2E, docs, screenshots

**Files:** Create `apps/web/e2e/seller-stock.spec.ts`; modify `e2e/screenshots.spec.ts` (Stock list + product stock at 390/1440 if the spec covers seller pages); `README.md` (seller stock API rows + Stock section); `docs/adr/0018-sellers-manage-stock.md`; `docs/how-it-works.pt-BR.md` short paragraph.

- [ ] Step 1: E2E `a seller receives and writes off stock, and sees the ledger`: new seller + product (stock 10) → Stock nav → row shows 10 available → open product → receive 5 "Delivery" → "Received 5 units." and Available 15 → write off 20 → refused message, still 15 → write off 3 "Damaged" → history top row "Written off" "Damaged · by you" −3 → another seller opening the URL gets the not-found page.
- [ ] Step 2: Run against `docker compose up -d --build` → PASS. Full orders suite and web suite green.
- [ ] Step 3: ADR 0018 (ownership through the catalog with the seller's key, why not a seller_id copy in orders; actor column; per-seller idempotency scope; summary page cap). README and study guide.
- [ ] Step 4: Commit `docs: seller stock ADR, README, e2e`.
