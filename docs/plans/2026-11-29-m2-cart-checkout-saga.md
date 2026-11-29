# M2 Cart, Checkout and Order Saga Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Shoppers fill a cart from the Balaio catalog, check out (stock reserved), and pay the order by card or Pix through the Vintém payments sandbox using the Java SDK; an orchestrated saga confirms the order or compensates (release stock, void or refund).

**Architecture:** New Spring Boot service `services/orders` in the `balaio` monorepo with its own Postgres. It reads products from the catalog over HTTP, owns stock and reservations for now (inventory moves to its own service in M3), and talks to Vintém through the vendored SDK (`libs/vintem-sdk`). Local state changes happen in short transactions that lock the order row; remote calls happen outside transactions and are made safe by deterministic idempotency keys. A reconciler job (leased rows, `FOR UPDATE SKIP LOCKED`) finishes anything a request left half-done, polls Pix charges, expires unpaid orders, and a signed webhook endpoint speeds Pix confirmation up.

**Tech Stack:** Java 21, Spring Boot 3.5.16, JdbcClient, Flyway, Postgres 16, Testcontainers, JDK `HttpServer` fakes for catalog and Vintém in tests, vintem-sdk 0.1.0 (vendored source).

**Spec:** `docs/superpowers/specs/2026-11-29-portfolio-roadmap-design.md` (Vitrine 2 — Market) and backlog item M2.

## Global Constraints

- Java 21 toolchain, Spring Boot 3.x, Gradle Kotlin DSL, Postgres 16. Everything runs locally with `docker compose up`.
- Money as integer minor units (`long …Minor` + ISO currency `BRL`), never floating point.
- Public text in English; `docs/how-it-works.pt-BR.md` in Portuguese. No reference-company names or visuals.
- Seed data labeled "(sample)"; sandbox values documented in the README.
- Every commit ends with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- Sessions never publish packages: the SDK is vendored as source (ADR 0004), not pulled from a registry.
- Follow catalog conventions: `JdbcClient` with explicit SQL, RFC 7807 problems with `type` `https://balaio.dev/problems/<slug>`, `ProblemHandler`, Testcontainers base class.

## Review Focus

- Double-click on "pay" (two parallel requests, same `Idempotency-Key`) → exactly one Vintém payment and one capture. Test in Task 5.
- Vintém answers after doing the work but the response is lost → the order still ends up confirmed (reconciler finds the payment by description) and never charges twice. Test in Task 6.
- Pix paid after the order expired or was cancelled → the payment is refunded automatically, stock stays released. Test in Task 7.
- Ten parallel checkouts for a product with 3 units → exactly 3 orders, stock never negative, losers reserve nothing. Test in Task 3.
- Vintém down → `503 payment-unavailable` with `Retry-After`, the order keeps its reservation until it expires, and a retry with the same key after recovery succeeds. Test in Task 5.

---

## File structure

```
libs/vintem-sdk/                       vendored SDK sources (unmodified) + build.gradle.kts + VENDORED.md
services/orders/build.gradle.kts, Dockerfile
services/orders/src/main/resources/application.yml
services/orders/src/main/resources/db/migration/V1__orders_schema.sql
services/orders/src/main/resources/db/seed/R__sample_stock.sql
services/orders/src/main/java/dev/balaio/orders/
  OrdersApplication.java
  error/OrdersException.java, ProblemHandler.java
  catalog/CatalogClient.java, CatalogProduct.java, CatalogUnavailableException.java
  cart/Cart.java, CartRepository.java, CartService.java, CartController.java, CartView.java
  inventory/StockRepository.java, StockController.java (admin), AdminAuthInterceptor.java, WebConfig.java
  order/Order.java, OrderStatus.java, OrderRepository.java, CheckoutService.java, OrderController.java, OrderView.java
  payment/PaymentAttempt.java, AttemptStatus.java, AttemptRepository.java, PaymentRequest.java,
          VintemConfig.java, OrderSaga.java, PaymentService.java, Reconciler.java, ReconcilerJob.java,
          VintemWebhookController.java
services/orders/src/test/java/dev/balaio/orders/
  IntegrationTestBase.java, FakeCatalog.java, FakeVintem.java
  cart/CartApiTest.java, order/CheckoutTest.java, order/CheckoutConcurrencyTest.java,
  payment/CardPaymentTest.java, payment/PaymentRecoveryTest.java, payment/PixPaymentTest.java,
  payment/ExpiryTest.java, inventory/StockAdminTest.java
docs/adr/0004-vendored-payments-sdk.md, docs/adr/0005-order-saga.md
compose.yaml, README.md, docs/how-it-works.pt-BR.md, settings.gradle.kts, .github/workflows/ci.yml (unchanged command)
```

## Data model (V1__orders_schema.sql)

```sql
cart(id UUID PK, status TEXT CHECK IN ('OPEN','CHECKED_OUT'), order_id UUID NULL, created_at, updated_at)
cart_item(cart_id FK, product_id UUID, quantity INT CHECK 1..10, added_at, PK(cart_id, product_id))
stock(product_id UUID PK, available INT NOT NULL CHECK (available >= 0), updated_at)
customer_order(id UUID PK, cart_id UUID UNIQUE, status TEXT CHECK IN ('AWAITING_PAYMENT','PAYMENT_PENDING','CONFIRMED','CANCELLED'),
  buyer_name, buyer_email, total_minor BIGINT CHECK > 0, currency CHAR(3) CHECK = 'BRL', current_attempt_id UUID NULL,
  decline_reason TEXT NULL, cancel_reason TEXT NULL CHECK IN ('EXPIRED','BUYER_CANCELLED'), expires_at, created_at, updated_at)
order_line(order_id FK, product_id, seller_id, sku, title, unit_price_minor BIGINT, quantity INT, PK(order_id, product_id))
reservation(order_id FK, product_id, quantity INT, status TEXT CHECK IN ('RESERVED','COMMITTED','RELEASED'), PK(order_id, product_id))
payment_attempt(id UUID PK, order_id FK, client_key TEXT, method TEXT CHECK IN ('CARD','PIX'), amount_minor BIGINT,
  pix_expires_in INT NULL, vintem_payment_id UUID NULL UNIQUE, status TEXT, decline_reason TEXT NULL,
  pix_copy_paste TEXT NULL, pix_expires_at TIMESTAMPTZ NULL, attempts INT DEFAULT 0, next_check_at TIMESTAMPTZ NULL,
  last_error TEXT NULL, created_at, updated_at, UNIQUE(order_id, client_key))
  -- status: SUBMITTED (sent, outcome unknown), AUTHORIZED, PIX_PENDING, SUCCEEDED, DECLINED, FAILED, VOIDED, EXPIRED, REFUNDED
webhook_event(id UUID PK, received_at)
```

Vintém idempotency keys are deterministic: authorize/create `balaio:<attemptId>`, capture `balaio:<attemptId>:capture`, void `…:void`, refund `…:refund`. Payment description: `Balaio order <orderId> payment <attemptId>` (max 200 chars, used by the reconciler to find a payment whose response was lost).

---

### Task 1: Vendor the SDK and scaffold the orders service

**Files:** Create `libs/vintem-sdk/**` (copy `vintem-sdk/java/src/main/java` at commit `5f48b4f`, LICENSE, `VENDORED.md` naming the commit and the copy command), `libs/vintem-sdk/build.gradle.kts` (`java-library`, Jackson BOM 2.21.4 `api` deps as upstream, Java 21 toolchain); modify `settings.gradle.kts` (include `libs:vintem-sdk`, `services:orders`); create `services/orders/build.gradle.kts` (same as catalog plus `implementation(project(":libs:vintem-sdk"))`), `OrdersApplication.java` (`@EnableScheduling`, `@ConfigurationPropertiesScan`), `application.yml`, `V1__orders_schema.sql`, `error/*`, `IntegrationTestBase.java`, `docs/adr/0004-vendored-payments-sdk.md`.

`application.yml` properties: `orders.catalog.url` (`ORDERS_CATALOG_URL`, default `http://localhost:8420`), `orders.vintem.base-url` (`VINTEM_BASE_URL`, `http://localhost:8411`), `orders.vintem.api-key` (`VINTEM_API_KEY`), `orders.vintem.webhook-secret` (`VINTEM_WEBHOOK_SECRET`, empty disables the endpoint → 404), `orders.admin-token` (`ORDERS_ADMIN_TOKEN`, empty → admin 404), `orders.checkout.reservation-ttl` (15m), `orders.reconciler.enabled` (true), `orders.reconciler.delay` (2s), datasource `ORDERS_DB_URL/USER/PASSWORD`, same Jackson strictness as catalog.

- [ ] Step 1: `OrdersApplicationTest.contextLoads()` plus `migrationsApplied()` asserting the 8 tables exist. Run `./gradlew :services:orders:test` → FAIL (no project).
- [ ] Step 2: Create the files above; `IntegrationTestBase` mirrors the catalog one (shared Postgres container, `api()` RestClient, properties `orders.reconciler.enabled=false`, `orders.admin-token=test-admin-token`, `orders.vintem.webhook-secret=<fixed whsec_ test secret>`, catalog and Vintém URLs from the static `FakeCatalog`/`FakeVintem` instances started in a static block).
- [ ] Step 3: `./gradlew build` → PASS (catalog tests still green). Commit `feat(orders): scaffold the orders service and vendor the vintem SDK`.

### Task 2: Catalog client and cart

**Interfaces — Produces:** `CatalogClient.get(UUID): Optional<CatalogProduct>` (404 → empty; connection error/5xx → `CatalogUnavailableException`); `CatalogProduct(UUID id, String sku, String title, long priceMinor, String currency, UUID sellerId, String sellerName)`; `CartService.create(): Cart`, `setItem(UUID cartId, UUID productId, int qty)`, `removeItem`, `view(UUID): CartView`.
`FakeCatalog` (test): JDK HttpServer serving `GET /products/{id}` from a `ConcurrentHashMap`, `put(product)`, `remove(id)`, `down(boolean)` → 503.

API: `POST /carts` → 201 `{id, status, items: [], subtotalMinor: 0, currency: "BRL"}`; `PUT /carts/{id}/items/{productId}` `{quantity}` → 200 cart (sets, not adds); `DELETE /carts/{id}/items/{productId}` → 200 cart; `GET /carts/{id}` → items with current `title`, `unitPriceMinor`, `lineTotalMinor`, `sellerName`, and `available:false` + no price when the product is gone from the catalog. Unknown cart → 404 `not-found`; checked-out cart writes → 409 `cart-checked-out` naming the order; unknown product on PUT → 422 `unknown-product`; quantity outside 1..10 → 422 `validation`; more than 30 lines → 422 `cart-full`; catalog down → 503 `catalog-unavailable` with `Retry-After: 5`.

- [ ] Step 1: `CartApiTest` covering each line above (`createsEmptyCart`, `setItemReplacesQuantity`, `removeItem`, `unknownProductRejected`, `quantityBounds`, `viewMarksVanishedProductUnavailable`, `catalogDownGives503`, `unknownCartGives404`). Run → FAIL.
- [ ] Step 2: Implement `catalog/*`, `cart/*` (RestClient with 2 s connect / 5 s read timeouts). Run → PASS. Commit `feat(orders): carts backed by the catalog`.

### Task 3: Stock, checkout and reservations

**Interfaces — Produces:** `StockRepository.reserve(UUID productId, int qty): boolean` (`UPDATE stock SET available = available - :q WHERE product_id = :p AND available >= :q`), `release(UUID orderId)` and `commit(UUID orderId)` (move `RESERVED` rows only, CAS on status; release adds quantities back); `CheckoutService.checkout(UUID cartId, Buyer buyer): CheckoutResult(OrderView order, boolean created)`; `OrderRepository.lock(UUID): Optional<Order>` (`SELECT … FOR UPDATE`); `OrderView` (id, status, lines, totalMinor, currency, expiresAt, buyer, payment summary, cancelReason, declineReason).

API: `POST /carts/{id}/checkout` `{buyer: {name (1..120), email (valid)}}` → 201 order `AWAITING_PAYMENT` with `expiresAt = now + reservation-ttl`; same cart again → 200 with the same order (double click); product gone → 409 `product-unavailable` listing ids; stock short → 409 `out-of-stock` with `detail` naming each product and its available units, and nothing reserved (transaction rolls back); empty cart → 422 `cart-empty`. `GET /orders/{id}` → order. `PUT /admin/stock/{productId}` `{available ≥ 0}` with `Authorization: Bearer <admin token>` → 200 `{productId, available}`; wrong token 401, admin disabled 404. Prices are snapshotted into `order_line` at checkout.

Flow: fetch every product from the catalog outside the transaction; then one transaction locks the cart row, returns the existing order if `order_id` is set, otherwise reserves each line in product-id order (avoids deadlocks between carts sharing products), inserts order, lines, reservations, marks the cart `CHECKED_OUT`.

- [ ] Step 1: `CheckoutTest` (`checkoutReservesStockAndSnapshotsPrices`, `secondCheckoutReturnsSameOrder`, `outOfStockReservesNothing`, `emptyCartRejected`, `vanishedProductRejected`, `totalIsSumOfLinesInCents`) + `CheckoutConcurrencyTest.tenBuyersThreeUnits` (10 carts, 10 threads, latch start → 3×201, 7×409, `stock.available == 0`, 3 orders) + `StockAdminTest`. Run → FAIL.
- [ ] Step 2: Implement `inventory/*`, `order/*`. Run → PASS. Commit `feat(orders): checkout with stock reservations`.

### Task 4: The saga core (`OrderSaga`)

**Interfaces — Produces:** `enum NextAction { NONE, CAPTURE, VOID, REFUND }`; `OrderSaga.apply(UUID attemptId, dev.vintem.sdk.model.Payment payment): NextAction` — one transaction: lock order, lock attempt, store `vintem_payment_id`, map the payment:

| Vintém status | attempt → | order, if this is the current attempt | next |
|---|---|---|---|
| DECLINED | DECLINED (+reason) | PAYMENT_PENDING → AWAITING_PAYMENT, `decline_reason` set | NONE |
| AUTHORIZED | AUTHORIZED | stays PAYMENT_PENDING | CAPTURE, or VOID if order CANCELLED |
| PENDING (Pix) | PIX_PENDING (+copyPaste, expiresAt) | stays PAYMENT_PENDING | NONE |
| CAPTURED / PAID | SUCCEEDED | → CONFIRMED, reservations COMMITTED | NONE, or REFUND if order CANCELLED |
| VOIDED / EXPIRED | VOIDED / EXPIRED | PAYMENT_PENDING → AWAITING_PAYMENT | NONE |
| PARTIALLY_REFUNDED / REFUNDED | REFUNDED | unchanged | NONE |

Also `OrderSaga.cancel(UUID orderId, CancelReason): OrderView` — AWAITING_PAYMENT or PAYMENT_PENDING → CANCELLED, release reservations; returns the order; for `BUYER_CANCELLED` with a card attempt in SUBMITTED/AUTHORIZED → 409 `payment-in-progress`. Already CANCELLED → unchanged; CONFIRMED → 409 `order-confirmed`.
Applying the same payment twice is a no-op (status transitions are conditional).

- [ ] Step 1: Saga is exercised through Tasks 5–7 API tests; here write `OrderSagaTest` directly against the bean with hand-built SDK `Payment` records: `declineReturnsOrderToAwaitingPayment`, `captureConfirmsAndCommitsStock`, `applyingTwiceIsNoop`, `authorizedOnCancelledOrderAsksForVoid`, `paidOnCancelledOrderAsksForRefund`, `cancelReleasesStock`. Run → FAIL.
- [ ] Step 2: Implement `PaymentAttempt`, `AttemptRepository`, `OrderSaga`. Run → PASS. Commit `feat(orders): order saga state machine`.

### Task 5: Card and Pix payment requests

**Interfaces — Consumes:** `OrderSaga`. **Produces:** `PaymentService.pay(UUID orderId, String clientKey, PaymentRequest req): PayResult(OrderView order, int httpStatus)`; `PaymentService.runNextAction(UUID attemptId, NextAction)`; `VintemConfig` bean `VintemClient` (timeout 5 s, maxRetries 1).
`PaymentRequest(method CARD|PIX, CardInput card)`; `CardInput(number, expMonth, expYear, cvc, holderName)` — never stored or logged (`toString` masks).
`FakeVintem` (test): HttpServer implementing `POST /payments/card` (number ending `0005` → DECLINED `do_not_honor`, otherwise AUTHORIZED), `/payments/pix` (PENDING, txid, copyPaste, expiresAt), `GET /payments/{id}`, `GET /payments?limit&startingAfter` (newest first), `POST /payments/{id}/capture|void|refunds`; idempotency by `Idempotency-Key` (same body → stored response + `Idempotent-Replayed: true`; different body → 409 `https://vintem.dev/problems/idempotency-conflict`); counters `createdPayments()`, `captures()`; switches `down(boolean)` (503 for everything), `dropNextResponse()` (process then close the socket without answering), `failCaptures(boolean)`; `payPix(UUID)`. Synchronize state on one lock.

API: `POST /orders/{id}/payments` with required `Idempotency-Key` (1..100 chars, else 400 `validation`).
- Lock order; if an attempt with this key exists: different method → 409 `idempotency-conflict`; else reuse it (resend). New key: order must be AWAITING_PAYMENT (PAYMENT_PENDING → 409 `payment-in-progress`, CONFIRMED → 409 `order-confirmed`, CANCELLED → 409 `order-cancelled`, past `expires_at` → 409 `order-expired`); insert attempt (SUBMITTED, Pix `pix_expires_in = max(60, seconds until expires_at)`), set `current_attempt_id`, order → PAYMENT_PENDING. Commit.
- Outside the transaction call Vintém (`createCard`/`createPix` with key `balaio:<attemptId>`), `apply`, then run CAPTURE inline.
- Responses: CONFIRMED → 200; Pix pending → 202 with `payment.pix.copyPaste`; declined → 402 `payment-declined` with the reason (order back to AWAITING_PAYMENT, new key needed for another card); Vintém 409 idempotency-conflict → 409 `idempotency-conflict`; Vintém 409 idempotency in progress → 409 `payment-in-progress`; other Vintém 4xx → attempt FAILED, order → AWAITING_PAYMENT, 422 `payment-rejected` with Vintém's detail; `VintemConnectionException`/5xx → attempt stays SUBMITTED with `next_check_at = now + 30s`, 503 `payment-unavailable`, `Retry-After: 5`, detail "retry with the same Idempotency-Key"; capture failing after authorization → 202, order PAYMENT_PENDING, attempt `next_check_at = now` for the reconciler.

- [ ] Step 1: `CardPaymentTest`: `approvedCardConfirmsOrder` (CONFIRMED, fake captured 1, stock committed), `declineThenOtherCardConfirms` (402 then new key → 200), `sameKeyTwiceChargesOnce` (second call 200, `createdPayments()==1`, `captures()==1`), `sameKeyDifferentCardConflicts` (409), `doubleClickInParallel` (2 threads same key → both 200 or one 409 `payment-in-progress`; `createdPayments()==1`, `captures()==1`), `newKeyWhilePendingRejected`, `missingKeyRejected`, `paymentOnConfirmedOrderRejected`, `vintemDownGives503ThenSameKeySucceeds`. `PixPaymentTest.pixChargeReturnsCopyPaste` (202, PAYMENT_PENDING, copyPaste non-empty). Run → FAIL.
- [ ] Step 2: Implement `VintemConfig`, `PaymentService`, `OrderController` endpoint. Run → PASS. Commit `feat(orders): pay orders by card or Pix through vintem`.

### Task 6: Reconciler (recovery and expiry)

**Interfaces — Produces:** `Reconciler.runOnce(): int` (rows handled), driven by `ReconcilerJob` (`@Scheduled(fixedDelayString = "${orders.reconciler.delay:2s}")`, off when `orders.reconciler.enabled=false`).

Each pass:
1. Claim up to 20 attempts with status in (SUBMITTED, AUTHORIZED, PIX_PENDING) or (SUCCEEDED with order CANCELLED and not refunded) and `next_check_at <= now()`: `UPDATE … SET next_check_at = now() + 30s, attempts = attempts + 1 WHERE id IN (SELECT … FOR UPDATE SKIP LOCKED LIMIT 20) RETURNING *`.
2. Per attempt: with `vintem_payment_id` → `GET /payments/{id}`, `apply`, run next action. Without it: PIX → resend `createPix` with the same key and stored body; CARD → scan `listAll(100)` newest first, stop at payments created more than 60 s before the attempt, match `description`; found → `apply`; not found and the order is CANCELLED → attempt FAILED (no charge exists). Errors → `last_error`, backoff `next_check_at = now + min(2^attempts, 300) s`. Set `next_check_at` NULL when the attempt reaches a terminal status.
3. Expire: orders AWAITING_PAYMENT/PAYMENT_PENDING with `expires_at < now()` → `OrderSaga.cancel(EXPIRED)`, attempts AUTHORIZED get `next_check_at = now()` (so step 2 voids them), PIX_PENDING ones keep being polled (paid late → refund).

- [ ] Step 1: `PaymentRecoveryTest`: `lostAuthorizeResponseIsFoundByDescription` (`dropNextResponse()`, pay → 503; `runOnce()` → CONFIRMED, `createdPayments()==1`, `captures()==1`), `failedCaptureIsRetried` (`failCaptures(true)` → 202; heal; `runOnce()` → CONFIRMED), `submittedCardWithNoChargeFailsAfterExpiry`. `ExpiryTest`: `unpaidOrderExpiresAndReleasesStock`, `authorizedAttemptOnExpiredOrderIsVoided`. Tests move time by updating `expires_at`/`next_check_at` in SQL. Run → FAIL.
- [ ] Step 2: Implement `Reconciler`, `ReconcilerJob`. Run → PASS. Commit `feat(orders): reconciler finishes, recovers and expires payments`.

### Task 7: Pix completion (poll + webhook) and cancellation

API: `POST /webhooks/vintem` — 404 when no secret; verifies with `dev.vintem.sdk.webhook.Webhooks.verify(secret, headers, rawBody)` on the raw `byte[]` body; failure → 400 `invalid-signature`; inside one transaction insert `webhook_event` (`ON CONFLICT DO NOTHING`; duplicate → 200 without work), find the attempt by `vintem_payment_id` (none → 200, ignored), `apply`, and set `next_check_at = now()` when the next action is not NONE (the reconciler performs it). `POST /orders/{id}/cancel` → `OrderSaga.cancel(BUYER_CANCELLED)` → 200.

- [ ] Step 1: `PixPaymentTest`: `paidPixConfirmedByPolling` (`payPix`, `runOnce()` → CONFIRMED), `paidPixConfirmedByWebhook` (signed with `Webhooks.sign`, CONFIRMED without `runOnce`), `duplicateWebhookIsHarmless`, `badSignatureRejected` (400), `pixPaidAfterCancelIsRefunded` (cancel → stock released; `payPix`; `runOnce()` twice → fake refund recorded, order stays CANCELLED, attempt REFUNDED), `cancelWhileCardAuthorizingRejected`. Run → FAIL.
- [ ] Step 2: Implement `VintemWebhookController`, cancel endpoint. Run → PASS. Commit `feat(orders): Pix webhooks, polling fallback and order cancellation`.

### Task 8: Compose, seed, docs

**Files:** `services/orders/Dockerfile` (as catalog's), `R__sample_stock.sql` (stock for the 41 sample products `00000000-0000-4000-b200-0000000000NN`; product 01 gets 2 units to show out-of-stock), `compose.yaml` (`orders-postgres` postgres:16-alpine, `orders` on `${ORDERS_PORT:-8421}`, `ORDERS_CATALOG_URL=http://catalog:8080`, `VINTEM_BASE_URL=${VINTEM_BASE_URL:-http://host.docker.internal:8411}`, `VINTEM_API_KEY=${VINTEM_API_KEY:-vk_test_SamplePadariaCentralSandbox00001}`, `VINTEM_WEBHOOK_SECRET=${VINTEM_WEBHOOK_SECRET:-}`, `ORDERS_ADMIN_TOKEN=sandbox-admin-token`, `extra_hosts host.docker.internal:host-gateway`, seed locations), `docs/adr/0005-order-saga.md`, README (architecture, walkthrough: cart → checkout → card pay → Pix pay via vintem sandbox → webhook registration, API table, Vintém-down behaviour), `docs/how-it-works.pt-BR.md` (new section on the saga).

- [ ] Step 1: `./gradlew clean build` green.
- [ ] Step 2: With vintem's compose running, `docker compose up --build -d`; walk the README: card order → CONFIRMED; Pix order → pay via `localhost:8411/sandbox/pix/<txid>/pay` → CONFIRMED within a few seconds; stop vintem payments → pay gives 503; `docker compose down`.
- [ ] Step 3: Commit `feat: orders in compose, sample stock, ADRs and docs`.
