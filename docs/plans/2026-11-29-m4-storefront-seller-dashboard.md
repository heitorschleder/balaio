# M4 — Storefront and seller dashboard (Balaio) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** One Next.js app in `balaio/apps/web` where shoppers search, open products, fill a cart, check out and pay (card or Pix) through the orders service, and where sellers sign in with their API key to list, create, edit and publish their products.

**Architecture:** The browser never calls the Java services. Server components read from catalog (`:8420`) and orders (`:8421`); server actions do every write. The cart id and the seller API key live in httpOnly cookies. Payment idempotency keys are minted on the server and ride in a hidden field, so resending the same form after a 503 cannot charge twice, and a decline hands the form a fresh key. One small backend addition: `GET /seller/me` in catalog, so sign-in can check a key and the dashboard can show the seller's name.

**Tech Stack:** Next.js 16 (App Router, server actions, `output: "standalone"`), React 19, TypeScript strict, CSS modules + `tokens.css`, Vitest, Playwright. Same versions and layout as `vintem/apps/dashboard` (P5). Java 21 / Spring Boot 3.5 for the catalog endpoint.

**Spec:** `docs/superpowers/specs/2026-11-29-portfolio-roadmap-design.md` (Vitrine 2: "Loja + painel do vendedor (Next.js)"); backlog item M4.

## Global Constraints

- Next.js + TypeScript strict; Node 20; versions pinned like `vintem/apps/dashboard/package.json` (next ^16.4.6, react ^19.3.1, typescript ^6.0.3, vitest ^4.1.12, @playwright/test ^1.65.1, eslint-config-next ^16.4.6).
- Read `node_modules/next/dist/docs/` before using a Next.js API you have not used in this repo (the installed version may differ from memory). Keep the `AGENTS.md` block `next dev` writes.
- Money is integer minor units + ISO currency, formatted `R$ 1.234,56`; never floats. Amount input parsed with digit strings (copy `vintem/apps/dashboard/lib/money.ts` + its tests).
- `docs/DESIGN-RULES.md` binding: dense, plain UI, one accent, status always with a text label, no images we do not have (products have no photos; do not draw placeholders), no fake data. Sample data is labeled "(sample)" by the seed already.
- Own identity: Balaio tokens, not Vintém's teal. Accent: deep ochre `#8a4a10` (hover `#6f3b0c`, subtle `#f6ece1`, focus `#a85a14`). Neutrals warm grey. Contrast ≥ 4.5:1 for text.
- UI copy in English; product titles stay as the seller wrote them (Portuguese sample data).
- Web published on `127.0.0.1:${WEB_PORT:-8423}` (8422 is shipping in M3). Container port 3000.
- Commits end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.

## Review Focus

1. Double click on "Pay" or "Place order" → one charge, one order. Covered: `SubmitButton` disables while pending; checkout is idempotent server-side per cart; payment key fixed per form (Task 5 test `keeps the key after unavailable`).
2. Card declined, then paid with another card from the same page without reload → second attempt uses a new Idempotency-Key and succeeds (Task 5 unit test + e2e in Task 8).
3. Seller edits a product another tab changed → 412 shown as "changed since you opened it", nothing overwritten (Task 7 unit test on `If-Match` + e2e).
4. Catalog search down (OpenSearch) or orders down → storefront page renders with an explicit message, not a 500 (Task 3 test `search-unavailable`, Task 4 cart page `unavailable`).
5. Cart cookie pointing at a checked-out or unknown cart → the shopper gets a fresh cart, and a checked-out cart links to its order (Task 4 test on `resolveCart`).

---

## File structure (apps/web)

```
apps/web/
  package.json, tsconfig.json, next.config.ts, eslint.config.mjs, vitest.config.ts,
  playwright.config.ts, Dockerfile, .dockerignore, .gitignore, AGENTS.md
  app/
    tokens.css, globals.css, layout.tsx (html/body only)
    (shop)/layout.tsx, shop.module.css     header: Balaio, search box, Cart (n), "Sell on Balaio" link to /seller
    (shop)/page.tsx                        search results + facets + sort + pagination
    (shop)/products/[id]/page.tsx, AddToCartForm.tsx, actions.ts
    (shop)/sellers/[slug]/page.tsx         seller name + count + results filtered by seller
    (shop)/cart/page.tsx, CartLines.tsx, CheckoutForm.tsx, actions.ts
    (shop)/orders/[id]/page.tsx, PayForm.tsx, PixPanel.tsx, CancelOrderButton.tsx, actions.ts
    seller/login/page.tsx, SignInForm.tsx, actions.ts
    seller/(app)/layout.tsx, shell.module.css   top bar: seller name, Products, Sign out
    seller/(app)/products/page.tsx              table, status filter, pagination
    seller/(app)/products/new/page.tsx
    seller/(app)/products/[id]/page.tsx
    seller/(app)/products/ProductForm.tsx, actions.ts
    seller/session/end/route.ts                 deletes the cookie from a render path (as in P5)
  components/  SubmitButton.tsx, StatusBadge.tsx, Money.tsx(if needed), controls.module.css, table.module.css, FormMessage.tsx
  lib/
    http.ts          serviceFetch + ApiError (base URL per service, problem+json → slug)
    catalog.ts       typed calls: search, product, categories, seller, sellerMe, seller products CRUD
    orders.ts        typed calls: carts, checkout, order, pay, cancel
    types.ts         API shapes (mirror the Java records)
    money.ts         copied from vintem dashboard
    problems.ts      slug → shopper/seller message
    search-params.ts parse/serialize storefront query (q, category, seller, sort, minPrice, maxPrice, page)
    cart-cookie.ts   cart id cookie + resolveCart
    seller-session.ts seller key cookie (like vintem lib/session.ts)
    payment-key.ts   newPaymentKey(), nextKeyAfter(result)
    action-result.ts
  e2e/ shop.spec.ts, seller.spec.ts, screenshots.spec.ts, sandbox.ts
```

---

### Task 1: `GET /seller/me` in catalog

**Files:**
- Modify: `services/catalog/src/main/java/dev/balaio/catalog/seller/SellerController.java` (or new `SellerMeController.java` in the same package)
- Test: `services/catalog/src/test/java/dev/balaio/catalog/seller/SellerApiTest.java`

**Interfaces:** Produces `GET /seller/me` → `200 {"id","slug","name","activeProducts"}` (the existing `SellerService.SellerView`), `401 unauthenticated` without a valid key (the existing interceptor on `/seller/**`).

- [ ] Step 1: test `sellerReadsOwnProfile`: `TestSellers.create(api())`, GET `/seller/me` with its bearer → 200, slug/name match, `activeProducts` 0; without auth → 401 `/unauthenticated`.
- [ ] Step 2: run `./gradlew :services:catalog:test --tests '*SellerApiTest*'` → FAIL (404).
- [ ] Step 3: implement `@GetMapping("/seller/me") SellerView me(@RequestAttribute(CurrentSeller.ATTRIBUTE) Seller seller)` returning `sellers.view(seller.slug())`.
- [ ] Step 4: test passes. Add the row to the README API table.
- [ ] Step 5: commit `feat(catalog): GET /seller/me for the seller dashboard`.

### Task 2: App scaffold, tokens, HTTP client

**Files:** everything under `apps/web` config, `app/layout.tsx`, `app/tokens.css`, `app/globals.css`, `lib/http.ts`, `lib/types.ts`, `lib/money.ts`(+test), `lib/problems.ts`(+test), `lib/action-result.ts`, `components/SubmitButton.tsx`, `components/controls.module.css`, `components/table.module.css`, `components/StatusBadge.tsx`. `.github/workflows/ci.yml` gets a `web` job (lint, typecheck, test, build) like vintem's `dashboard` job.

**Interfaces (Produces):**
- `class ApiError extends Error { status: number; type: string; detail: string }` — `type` is the slug after `https://balaio.dev/problems/`, `"unavailable"` for network/timeout (status 0), `"unknown"` otherwise.
- `serviceFetch<T>(service: "catalog" | "orders", path: string, opts?: { method?: "GET"|"POST"|"PUT"|"DELETE"; body?: unknown; headers?: Record<string,string>; bearer?: string }): Promise<{ data: T; etag: string | null }>` — base URLs from `CATALOG_URL` (default `http://localhost:8420`) and `ORDERS_URL` (default `http://localhost:8421`); `cache: "no-store"`; 10 s timeout.
- `problemMessage(error: ApiError): string` — maps at least: `search-unavailable`, `catalog-unavailable`, `out-of-stock`, `product-unavailable`, `cart-empty`, `cart-full`, `cart-checked-out`, `payment-declined`, `payment-in-progress`, `payment-unavailable`, `payment-rejected`, `payment-closed`, `order-confirmed`, `order-cancelled`, `order-expired`, `idempotency-conflict`, `duplicate-sku`, `unknown-category`, `version-mismatch`, `not-found`, `unavailable`; `validation` uses `detail`; fallback names the HTTP status.
- `formatMinor`, `parseAmount` (copied).

- [ ] Step 1: `lib/http.test.ts` against a `node:http` server: 200 JSON + `ETag` returned; problem+json 409 `.../out-of-stock` → `ApiError(409,"out-of-stock",detail)`; closed port → `ApiError(0,"unavailable")`; bearer header sent when given. `lib/problems.test.ts`: `validation` returns detail; unknown slug → message containing the status.
- [ ] Step 2: `npm test` → FAIL.
- [ ] Step 3: implement; `npm run lint && npm run typecheck && npm test && npm run build` green.
- [ ] Step 4: commit `feat(web): Next.js app scaffold, tokens and service client`.

### Task 3: Storefront search, product and seller pages

**Files:** `lib/search-params.ts`(+test), `lib/catalog.ts`, `app/(shop)/layout.tsx`, `(shop)/page.tsx`, `(shop)/products/[id]/page.tsx`, `(shop)/sellers/[slug]/page.tsx`, CSS modules.

**Interfaces:**
- `parseSearchParams(raw: Record<string, string | string[] | undefined>): StoreQuery` with `StoreQuery = { q?: string; category?: string; seller?: string; sort?: "relevance"|"price_asc"|"price_desc"|"newest"; minPrice?: number; maxPrice?: number; page: number }`. Prices in the URL are whole reais (`minPrice=50` → 5000 minor sent to the API). Invalid values are dropped, page < 1 → 1, page × 20 > 1000 → clamped to 50.
- `toSearchUrl(query: StoreQuery, change: Partial<StoreQuery>): string` — changing anything but `page` resets page to 1.
- `catalog.search(q: StoreQuery): Promise<SearchResult>`, `catalog.product(id)`, `catalog.categories()`, `catalog.seller(slug)`.

Page content:
- Search: left column (stacks above results under 720 px) with category facet and seller facet (links with counts, active one marked and removable), price range form (min/max reais). Results as a dense list: title (link), category, seller (link), price right-aligned tabular. Header line "N results" + sort `<select>` inside a GET form (works without JS). Pagination: Previous/Next + "Page x of y". Empty: "No products match …" with a link to clear filters. `search-unavailable` → inline notice "Search is temporarily unavailable. Product pages still work." (no 500).
- Product: title, price, seller link, category, SKU, description (pre-wrapped), add-to-cart form (Task 4). Not found → `notFound()`.
- Seller: name, "N active products", then the search view filtered by `seller=<slug>`.

- [ ] Step 1: `search-params.test.ts`: `{minPrice:"50"}` → `minPrice: 50` (reais); `searchPath({minPrice:50, page:1})` (exported from `lib/catalog.ts`, builds the API path) contains `minPrice=5000`; `sort=bogus` dropped; `page=0` → 1; `page=99` → 50; `toSearchUrl({q:"cafe",page:3},{category:"cozinha"})` → `/?q=cafe&category=cozinha`.
- [ ] Step 2: FAIL; Step 3: implement lib + pages; Step 4: green + build.
- [ ] Step 5: commit `feat(web): storefront search, product and seller pages`.

### Task 4: Cart and checkout

**Files:** `lib/cart-cookie.ts`(+test), `lib/orders.ts`, `(shop)/products/[id]/AddToCartForm.tsx`, `(shop)/products/[id]/actions.ts`, `(shop)/cart/*`.

**Interfaces:**
- Cookie `balaio_cart` (httpOnly, sameSite lax, path /, 30 days).
- `resolveCart(cartId: string | null, fetchCart: (id) => Promise<CartView>): Promise<{ kind: "none" } | { kind: "open"; cart: CartView } | { kind: "checked-out"; orderId: string } | { kind: "gone" }>` — 404 → `gone` (caller treats as none); `status !== "OPEN"` with `orderId` → `checked-out`. Pure, unit-tested.
- Actions: `addToCart(productId, quantity)` creates a cart when the cookie is missing/gone/checked-out (adding to an existing line sets quantity = current + added, cap 99 as the UI max); `setQuantity(productId, quantity)` (0 removes); `removeLine(productId)`; `checkout(prev, form)` → on success clears the cookie and redirects to `/orders/<id>`.
- Header shows item count from the cookie's cart (0 when none; orders down → no count, no error).

Cart page: lines table (title, seller, unit price, quantity select/input with Update, line total, Remove), unavailable lines flagged "No longer for sale — remove it to check out", subtotal; checkout form (name, email) below; empty state "Your cart is empty" + link to search; checked-out cart → "This cart became order …" link. Errors (`out-of-stock`, `product-unavailable`, `cart-empty`, `unavailable`) shown in a `role="alert"` message.

- [ ] Step 1: `cart-cookie.test.ts` for all four `resolveCart` outcomes and that a non-404 ApiError propagates.
- [ ] Step 2–4: FAIL → implement → green.
- [ ] Step 5: commit `feat(web): cart and checkout`.

### Task 5: Order page and payment

**Files:** `lib/payment-key.ts`(+test), `(shop)/orders/[id]/*`.

**Interfaces:**
- `newPaymentKey(): string` → `web-<uuid>` (crypto.randomUUID).
- `type PayResult = { status: "idle"|"paid"|"pending"|"error"; message: string; key: string }`.
- `nextKeyAfter(error: ApiError, key: string): string` — new key for `payment-declined`, `payment-closed`, `payment-rejected`, `idempotency-conflict`; same key for `unavailable`, `payment-unavailable`, `payment-in-progress` and anything else (resending can't double-charge).
- Action `pay(orderId, prev: PayResult, form)` — reads `method` (CARD|PIX), card fields (number digits only, `MM/YY` expiry split, cvc, holder), key from the hidden field; 200 → `paid`; 202 → `pending`; errors → message + `nextKeyAfter`. Never logs card fields. `cancelOrder(orderId)`.
- Page reads `GET /orders/{id}`; not found → 404.

Page: order number (short id + copy full id), status badge (Awaiting payment / Payment pending / Confirmed / Cancelled), lines table, total, "Pay by <time>" when `expiresAt`; pay form only when AWAITING_PAYMENT (method radio Card/Pix; card fields with `autocomplete="cc-number"` etc.; a "Sandbox" note with the test card numbers 4111 1111 1111 1111 approves, ending 0005 declines). Pix pending → `PixPanel`: copy-paste code in a read-only textarea + Copy button, expiry time, and `router.refresh()` every 5 s while pending (stops otherwise; no animation). Confirmed → "Paid" summary. Cancelled → reason text. Cancel button for AWAITING_PAYMENT/PIX pending orders.

- [ ] Step 1: `payment-key.test.ts`: declined → different key; `payment-unavailable` → same key; `unavailable` → same; key format `/^web-[0-9a-f-]{36}$/`.
- [ ] Step 2–4: FAIL → implement → green.
- [ ] Step 5: commit `feat(web): order page with card and Pix payment`.

### Task 6: Seller sign-in and session

**Files:** `lib/seller-session.ts`, `app/seller/login/*`, `app/seller/(app)/layout.tsx`, `app/seller/session/end/route.ts`, `app/seller/page.tsx` (redirect to products).

**Interfaces:**
- Cookie `balaio_seller` (httpOnly, sameSite strict, path `/seller`, 8 h, secure when `WEB_COOKIE_SECURE=true`).
- `signIn(prev, form)`: key must match `/^bk_test_[A-Za-z0-9]{32}$/` ("Seller API keys start with bk_test_ followed by 32 letters and digits."); calls `GET /seller/me`; 401 → "This API key is not valid."; else starts session, redirects `/seller/products`.
- `sellerApi<T>(path, opts)` wraps `serviceFetch("catalog", …, {bearer})`; a 401 ends the session (action) or redirects through `/seller/session/end?reason=invalid-key` (render), as P5 does.
- `getSeller = cache(() => sellerApi<SellerMe>("/seller/me"))`.

- [ ] Step 1: `app/seller/login/actions.test.ts` (mock `next/headers`, `next/navigation` with `vi.mock` as vintem's `app/login/actions.test.ts` does): bad format → error without calling the API; 401 → "not valid"; ok → cookie set + redirect.
- [ ] Step 2–4: FAIL → implement → green.
- [ ] Step 5: commit `feat(web): seller sign-in with an API key`.

### Task 7: Seller products

**Files:** `app/seller/(app)/products/*`, `lib/catalog.ts` (seller calls), `lib/product-form.ts`(+test).

**Interfaces:**
- `parseProductForm(form: FormData): { ok: true; body: ProductRequest } | { ok: false; errors: Partial<Record<"sku"|"title"|"price"|"category", string>> }` — price via `parseAmount`, currency always BRL, status from select (DRAFT|ACTIVE|ARCHIVED), SKU only on create.
- `createProduct(prev, form)` → redirect to `/seller/products/<id>?saved=1`; `duplicate-sku` → field error on SKU.
- `updateProduct(id, prev, form)` sends `If-Match: "<version>"` from a hidden field; `version-mismatch` → form error "This product changed since you opened it (now version N). Reload to see the current values, then reapply your change." with a Reload link; success → message "Saved" and the new version in the form.
- List page: status filter (All / Draft / Active / Archived as links), table: SKU (mono), title (link to edit), category, price (right), status badge, updated (date-time pt-BR). Fetch `size=21`, show 20, Next link when 21 came back. Empty: "You have no products yet." + "New product" link.

- [ ] Step 1: `product-form.test.ts`: "49,90" → 4990; empty title → error; bad SKU → error; create includes sku, update omits it. `actions.test.ts`: update passes `If-Match: "3"`; 412 maps to the mismatch message.
- [ ] Step 2–4: FAIL → implement → green.
- [ ] Step 5: commit `feat(web): seller product list, create and edit`.

### Task 8: Compose, e2e, docs

**Files:** `compose.yaml` (service `web`, build `apps/web`, env `CATALOG_URL=http://catalog:8080`, `ORDERS_URL=http://orders:8080`, ports `127.0.0.1:${WEB_PORT:-8423}:3000`, depends on catalog/orders healthy, healthcheck `wget /`), `apps/web/e2e/*`, `docs/adr/0006-web-app.md`, README (status, architecture, run, walkthrough, tests), `docs/how-it-works.pt-BR.md` (section "Loja e painel do vendedor").

E2E (Playwright, against `docker compose up`; card/Pix tests need Vintém running and are skipped with a clear reason when `VINTEM_URL` `/actuator/health` is down):
- `shop.spec.ts`: search "cafe" → open product → add 1 → cart shows line and subtotal → checkout → order Awaiting payment → pay with `4000000000070005` → declined message → pay with `4111111111111111` without reload → Confirmed. Second: Pix → code shown → `POST {VINTEM}/sandbox/pix/{txid}/pay` (txid from Vintém `GET /payments?limit=1` with sample key) → page reaches Confirmed within 20 s. Third (no Vintém): search with no results shows the empty state.
- `seller.spec.ts`: bad key → error; sample key Casa Aroma → product list; create draft with unique SKU → edit, set Active, save; open the same edit page in a second page, save there, then save the first → mismatch message; sign out.
- `screenshots.spec.ts` (run with `SCREENSHOTS=1`): every page at 390 and 1440 into `apps/web/e2e/screenshots/` (gitignored).

- [ ] Step 1: write compose + e2e; `docker compose up --build -d`; run `npx playwright test` → green.
- [ ] Step 2: screenshots, inspect each, fix issues.
- [ ] Step 3: ADR 0006 (one app, BFF via server components/actions, cookies, keys, no client calls to services, why no seller orders view yet), README, pt-BR guide.
- [ ] Step 4: `./gradlew build` and web `lint/typecheck/test/build` green; `docker compose down`.
- [ ] Step 5: commit `feat: web app in compose, e2e tests, ADR 0006 and docs`.

## Out of scope (recorded in ADR 0006 / PR)

- Seller order and stock views: orders has no seller-authenticated API; stock and shipments arrive with M3. A follow-up adds `/seller/orders` once M3 merges.
- Shipment tracking on the order page (M3's WebSocket) — follow-up after M3.
- Product photos: the catalog has none.
