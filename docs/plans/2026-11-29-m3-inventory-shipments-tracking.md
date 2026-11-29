# M3 Inventory, Shipments and Live Tracking Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** When an order is paid, Balaio turns it into one shipment per seller. A courier claims each shipment, picks it up, sends GPS positions and delivers it, and the buyer follows it live over a WebSocket. Stock gets a movement ledger and safe delta adjustments.

**Architecture:** Stock stays in the orders database (ADR 0006 explains why it is not split out yet), with a `stock_movement` ledger and idempotent delta adjustments. When the saga confirms an order, the same transaction queues an `order.confirmed` event through the transactional outbox of our own `spring-outbox-idempotency-starter`, vendored into `libs/reliability`. The starter relays it to Kafka. A new `services/shipping`, with its own Postgres, consumes the event, uses the starter's inbox to drop duplicates, and creates one shipment per seller package. Couriers use an API-key API to claim, pick up, report positions and deliver. Shoppers read `GET /tracking/{code}` or subscribe to `/ws/tracking/{code}`. Pushes go out after commit through an in-process registry, so the design assumes one shipping instance.

**Tech Stack:** Java 21, Spring Boot 3.5.16, Gradle Kotlin DSL, Postgres 16, Kafka 3.9.1 (apache/kafka, KRaft), Spring Kafka, Spring WebSocket (plain, no STOMP), Flyway, JdbcClient, Testcontainers (postgres, kafka), Awaitility.

**Spec:** `docs/superpowers/specs/2026-11-29-portfolio-roadmap-design.md` (Vitrine 2: "estoque, pedidos (saga), entregas com rastreio em tempo real (WebSocket)"); backlog item M3; ADR 0005 in balaio.

## Global Constraints

- Java 21 toolchain, Spring Boot 3.x, Gradle Kotlin DSL, Postgres 16, Kafka (KRaft, single broker in compose).
- Everything runs locally: `docker compose up` brings the stack up, migrations via Flyway, seed data, no manual DB setup.
- Public text (README, ADRs, code, commits) in English; `docs/how-it-works.pt-BR.md` in Portuguese.
- No brand, name, logo or visual from the reference companies. The tracking code prefix is `BL` (Balaio).
- Every commit ends with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- Follow balaio conventions: `JdbcClient`, problem+json with slug types (`OrdersException` style), records for views, no JPA, a constructor-injected `Clock` where time matters.
- Ports: catalog 8420, orders 8421, shipping **8422**. Kafka is not published to the host.
- GPS is a sandbox feature: positions come from the courier client (the M5 app simulates them). The service never makes positions up.

## Review Focus

1. A redelivered `order.confirmed` (relay resend after a crash, consumer rebalance) → still one shipment per (order, seller). Test: `ShipmentCreationTest.duplicateDeliveryCreatesOnce`.
2. Two couriers claim the same shipment at the same moment → one 200, the rest 409 `shipment-taken`. Test: `CourierFlowTest.parallelClaimsHaveOneWinner`.
3. A mobile client resends a buffered batch of positions, or sends them out of order → no duplicate rows, and the current position is the newest `recordedAt`, not the last received. Test: `PositionTest.resentAndOutOfOrderBatches`.
4. The stock operator sends the same adjustment twice (retry) → applied once. A write-off larger than what is available → 409, stock unchanged. Tests: `StockLedgerTest.adjustmentReplaysWithSameKey`, `writeOffBeyondAvailableIsRefused`.
5. Kafka down when an order is paid → payment and confirmation still succeed. The event waits in `outbox_message` and goes out when Kafka is back. Covered by the starter's own tests, and checked by hand on compose (`docker compose stop kafka`) in Task 9.

---

## File Structure

```
libs/reliability/                     vendored starter (Task 1)
  build.gradle.kts, VENDORED.md, src/main/** (copied from spring-outbox-idempotency-starter/starter/src/main)
services/orders/
  src/main/resources/db/migration/V2__shipping_address_and_stock_ledger.sql
  src/main/java/dev/balaio/orders/order/ShippingAddress.java        (Task 2)
  src/main/java/dev/balaio/orders/inventory/StockLedgerController.java, StockView.java, StockMovement.java (Task 3)
  src/main/java/dev/balaio/orders/order/OrderEvents.java            (Task 4)
services/shipping/                    new service (Tasks 5–8)
  build.gradle.kts, Dockerfile
  src/main/java/dev/balaio/shipping/
    ShippingApplication.java, ClockConfig.java
    error/ShippingException.java, error/ProblemHandler.java
    shipment/{Shipment, ShipmentStatus, ShipmentRepository, ShipmentCreator, OrderConfirmedListener, TrackingCodes, FailureReason}.java
    courier/{Courier, CourierRepository, CourierKeys, CourierAuthInterceptor, CurrentCourier, CourierController, AdminCourierController, AdminAuthInterceptor, WebConfig, ShipmentWorkflow}.java
    tracking/{PositionRepository, TrackingView, TrackingViews, TrackingController, TrackingChanged, TrackingSocketHandler, TrackingSessions, WebSocketConfig}.java
  src/main/resources/application.yml
  src/main/resources/db/migration/V1__shipping_schema.sql
  src/main/resources/db/seed/R__sample_courier.sql
docs/adr/0006-inventory-stays-in-orders.md, 0007-order-events-over-kafka.md, 0008-shipments-and-live-tracking.md
compose.yaml, README.md, docs/how-it-works.pt-BR.md, .github/workflows/ci.yml (comment only)
```

---

### Task 1: Vendor the reliability starter

**Files:**
- Create: `libs/reliability/build.gradle.kts`, `libs/reliability/VENDORED.md`, `libs/reliability/LICENSE` (copy), `libs/reliability/src/main/**` (copy)
- Modify: `settings.gradle.kts` (`include("libs:reliability")`)

**Interfaces:**
- Produces: `io.github.heitorschleder.reliability.outbox.Outbox#append(String topic, String key, String type, Object payload)`, `...inbox.Inbox#firstDelivery(String consumer, String messageId)`, `...idempotency.Idempotency#execute(String scope, String key, String fingerprint, Supplier<IdempotentResult> work)`, `Idempotency#fingerprint(String operation, Object request)`, `...idempotency.web.IdempotentResponses.toResponseEntity(IdempotentResponse)`. Schema in `classpath:io/github/heitorschleder/reliability/schema-postgresql.sql`; services copy it into their own migrations.

- [ ] **Step 1:** Copy `../spring-outbox-idempotency-starter/starter/src/main` to `libs/reliability/src/main`, along with the LICENSE.
- [ ] **Step 2:** Write `build.gradle.kts` as `java-library` with the starter's dependencies (the Spring Boot BOM through `io.spring.dependency-management`, the same `api`/`compileOnly`/annotationProcessor lines), and without `maven-publish`, javadoc or sources jars. Add the plugin version to match `services/*` (`io.spring.dependency-management` 1.1.7, the BOM from Spring Boot 3.5.16).
- [ ] **Step 3:** Write `VENDORED.md` in the format of `libs/vintem-sdk/VENDORED.md`: source repo `heitorschleder/spring-outbox-idempotency-starter`, directory `starter/src/main`, commit `e2b341a`, local changes none, update commands, tests stay upstream.
- [ ] **Step 4:** Run `./gradlew :libs:reliability:build`. Expected: BUILD SUCCESSFUL.
- [ ] **Step 5:** Commit `build: vendor the reliability starter (outbox, inbox, idempotency)`.

### Task 2: Shipping address on checkout

**Files:**
- Create: `services/orders/src/main/resources/db/migration/V2__shipping_address_and_stock_ledger.sql` (address part), `services/orders/src/main/java/dev/balaio/orders/order/ShippingAddress.java`
- Modify: `OrderController.java`, `CheckoutService.java` (`Buyer` → plus address), `Order.java`, `OrderRepository.java`, `OrderView.java`, `OrderViews.java`, `test/.../TestCarts.java`
- Test: `services/orders/src/test/java/dev/balaio/orders/order/CheckoutTest.java` (add cases)

**Interfaces:**
- Produces: `record ShippingAddress(String recipient, String street, String number, String complement, String district, String city, String state, String postalCode)` in `dev.balaio.orders.order`. `postalCode` is stored as 8 digits. `OrderRepository.Order` gains `ShippingAddress shippingAddress`, and `OrderView` gains `shippingAddress`.

Migration: nullable columns `ship_recipient, ship_street, ship_number, ship_complement, ship_district, ship_city, ship_state CHAR(2), ship_postal_code CHAR(8)` on `customer_order`. They are nullable because orders created before M3 have no address. The API requires them.

API: `CheckoutRequest(buyer, @NotNull @Valid ShippingAddressRequest shippingAddress)`. Field limits: recipient ≤120 (optional; defaults to the buyer's name), street ≤160, number ≤20, complement ≤80 optional, district ≤80, city ≤80, state one of the 27 UFs (case-insensitive, stored upper-case), postalCode `^\d{5}-?\d{3}$`.

- [ ] **Step 1: Failing tests** in `CheckoutTest`:
  - `checkoutKeepsTheShippingAddress`: checkout with `{"recipient":"Ana Lima","street":"Rua das Flores","number":"120","complement":"apto 31","district":"Centro","city":"Curitiba","state":"pr","postalCode":"80010-000"}` → 201, and `shippingAddress.state == "PR"`, `postalCode == "80010000"`. `GET /orders/{id}` returns the same.
  - `checkoutNeedsAValidAddress`: missing `shippingAddress` → 400 or 422 (whatever the existing `ProblemHandler` returns for bean validation; assert the existing code). State `"XX"` → same code. postalCode `"8001-000"` → same code.
  - `recipientDefaultsToBuyer`: no `recipient` → `shippingAddress.recipient == "Ana Lima"`.
- [ ] **Step 2:** Run `./gradlew :services:orders:test --tests '*CheckoutTest'`. Expected: the new tests FAIL.
- [ ] **Step 3:** Implement. Update `TestCarts.buyer()` to include a valid address so every existing test still checks out.
- [ ] **Step 4:** Run `./gradlew :services:orders:test`. Expected: all PASS.
- [ ] **Step 5:** Commit `feat(orders): shipping address on checkout`.

### Task 3: Stock movement ledger and delta adjustments

**Files:**
- Modify: `V2__shipping_address_and_stock_ledger.sql` (ledger part, plus the starter schema copied in), `inventory/StockRepository.java`, `inventory/StockController.java`, `order/CheckoutService.java` (pass `orderId` to `take`), `error/OrdersException.java`, `services/orders/build.gradle.kts` (`implementation(project(":libs:reliability"))`), `application.yml` (`reliability.outbox.relay.enabled` stays true; no extra keys needed here)
- Create: `inventory/StockLedgerController.java`, `inventory/StockView.java`, `inventory/StockMovement.java`
- Test: `services/orders/src/test/java/dev/balaio/orders/inventory/StockLedgerTest.java`

Schema:
```sql
CREATE TABLE stock_movement (
    id              BIGSERIAL PRIMARY KEY,
    product_id      UUID NOT NULL,
    kind            TEXT NOT NULL CHECK (kind IN ('SET', 'ADJUSTED', 'RESERVED', 'RELEASED', 'SOLD')),
    delta           INT  NOT NULL,          -- change to stock.available (0 for SOLD)
    available_after INT  NOT NULL,
    order_id        UUID,
    reason          TEXT,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX stock_movement_product_idx ON stock_movement (product_id, id DESC);
```
Plus the starter's three tables, copied verbatim from `schema-postgresql.sql`.

**Interfaces:**
- `StockRepository.take(UUID orderId, UUID productId, int quantity)` records RESERVED. `release(UUID orderId)` records one RELEASED per product. `commit(UUID orderId)` records one SOLD (delta 0) per product. `set(...)` records SET with delta = new − old, using `SELECT … FOR UPDATE` on the stock row. All of them write in the caller's transaction.
- New `StockRepository.adjust(UUID productId, int delta, String reason): OptionalInt` returns the new available, or empty when `available + delta < 0` (one conditional UPDATE … RETURNING). It creates the stock row on a positive delta if missing.
- `StockView(UUID productId, int available, int reserved, int sold, List<StockMovement> movements)`: reserved = sum of RESERVED reservation rows, sold = sum of COMMITTED, movements = latest 50, newest first.
- `StockMovement(long id, String kind, int delta, int availableAfter, UUID orderId, String reason, Instant createdAt)`.
- Endpoints (operator token, `/admin/**`):
  - `GET /admin/stock/{productId}` → 200 `StockView` (404 `not-found` when there is no stock row and no movements).
  - `POST /admin/stock/{productId}/adjustments`, `Idempotency-Key` required, body `{"delta": int (non-zero, |delta| ≤ 100000), "reason": string (required, ≤200)}` → 201 `StockView`. It runs through `Idempotency.execute("admin-stock", key, fingerprint("POST /admin/stock/" + productId + "/adjustments", body), …)`. The product must exist in the catalog (422 `unknown-product`, checked before the idempotent block). Insufficient stock → `OrdersException.insufficientStock(int available)`: 409 slug `insufficient-stock`, detail "only N units are available; reserved units cannot be written off". Throw it inside the work so the claim rolls back.
  - `PUT /admin/stock/{productId}` stays as is (initial load or a physical recount) and now records SET.

- [ ] **Step 1: Failing tests** in `StockLedgerTest`:
  - `ledgerFollowsAnOrder`: set 10 → checkout 3 → expire and run the reconciler (`ExpiryTest` shows how) → `GET` shows movements, newest first `RELEASED +3 (after 10)`, `RESERVED -3 (after 7)`, `SET +10 (after 10)`. A second product paid by card (`order()` + `pay(card("4242424242424242"))`) shows `SOLD 0`, and `sold == quantity`.
  - `adjustmentReplaysWithSameKey`: set 5, POST delta +4 with key `k1` twice → both 201, the second has header `Idempotent-Replayed: true`, and available is 9.
  - `sameKeyDifferentBodyConflicts`: key `k2` with +1, then -1 → 409.
  - `writeOffBeyondAvailableIsRefused`: set 2, checkout 1 (available 1, reserved 1), delta -2 → 409 `insufficient-stock`; available still 1, no ADJUSTED movement. The same key again with delta -1 → 201 (the failed claim rolled back, so the key is free).
  - `adjustmentNeedsKeyTokenAndValidBody`: no key → 400; delta 0 → 400 or 422 (match the existing handler); no token → 401.
- [ ] **Step 2:** Run `./gradlew :services:orders:test --tests '*StockLedgerTest'`. Expected: FAIL.
- [ ] **Step 3:** Implement. Check that the starter's `IdempotencyProblemHandler` and orders' `ProblemHandler` do not both claim the same exceptions; the starter's handler answers the idempotency ones.
- [ ] **Step 4:** Run `./gradlew :services:orders:test`. Expected: all PASS, including `CheckoutConcurrencyTest`.
- [ ] **Step 5:** Commit `feat(orders): stock movement ledger and idempotent adjustments`.

### Task 4: `order.confirmed` through the outbox to Kafka

**Files:**
- Create: `order/OrderEvents.java`
- Modify: `payment/OrderSaga.java` (SUCCEEDED branch), `services/orders/build.gradle.kts` (`org.springframework.kafka:spring-kafka`; test `org.testcontainers:kafka`), `application.yml`, `test/.../IntegrationTestBase.java` (KafkaContainer `apache/kafka:3.9.1`, `@ServiceConnection`)
- Test: `services/orders/src/test/java/dev/balaio/orders/order/OrderEventsTest.java`

**Interfaces:**
- Produces, consumed by Task 5: topic **`balaio.orders.v1`**, key = order id, header `message-type: order.confirmed`, header `message-id` (stable UUID, set by the starter). JSON payload:
```json
{"orderId":"…","confirmedAt":"2026-11-29T22:00:00Z",
 "buyer":{"name":"Ana Lima","email":"ana@example.com"},
 "shippingAddress":{"recipient":"…","street":"…","number":"…","complement":null,"district":"…","city":"…","state":"PR","postalCode":"80010000"},
 "packages":[{"sellerId":"…","sellerName":"…","items":[{"productId":"…","sku":"…","title":"…","quantity":2}]}]}
```
  Packages are grouped by `seller_id` and sorted by seller name. Items are in the order of `OrderRepository.lines`.
- `OrderEvents.confirmed(UUID orderId)` reads the order and its lines and calls `outbox.append("balaio.orders.v1", orderId.toString(), "order.confirmed", payload)`. `OrderSaga` calls it right after `stock.commit(orderId)`, inside the same transaction. An order with a null address (from before M3) sends `"shippingAddress": null`; shipping then refuses it as malformed (Task 5).

application.yml:
```yaml
spring.kafka:
  bootstrap-servers: ${ORDERS_KAFKA_BOOTSTRAP:localhost:9092}
  producer:
    acks: all
    properties: { enable.idempotence: true, max.block.ms: 5000, request.timeout.ms: 5000, delivery.timeout.ms: 10000 }
```

- [ ] **Step 1: Failing tests** in `OrderEventsTest`, with a plain `KafkaConsumer<String,String>` on the test container, a unique group id per test, filtering on key = order id:
  - `paidOrderPublishesOneConfirmedEvent`: an order with two products from two sellers (extend `FakeCatalog.add` with an overload that takes a seller id and name) paid by card → within 15 s exactly one record for the key, type header `order.confirmed`, two packages, address `state == "PR"`. Applying the same Vintém payment again (send the webhook twice, as `PixPaymentTest` does) → still one record after 3 s.
  - `unpaidOrderPublishesNothing`: an order cancelled by the buyer → no record within 3 s.
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run `./gradlew :services:orders:test`. Expected: all PASS.
- [ ] **Step 5:** Commit `feat(orders): publish order.confirmed through the transactional outbox`.

### Task 5: Shipping service and shipment creation

**Files:**
- Create: `services/shipping/**` scaffold (copy the structure of `services/orders`: build file with web, jdbc, validation, actuator, websocket, spring-kafka, flyway, postgres, `project(":libs:reliability")`; Dockerfile; `ShippingApplication`; `ClockConfig`; `error/ShippingException` + `ProblemHandler` in the orders style), `V1__shipping_schema.sql`, `shipment/*`
- Modify: `settings.gradle.kts` (`include("services:shipping")`)
- Test: `services/shipping/src/test/java/dev/balaio/shipping/IntegrationTestBase.java` (Postgres + Kafka containers, `RestClient api()` like orders), `shipment/ShipmentCreationTest.java`, `shipment/TrackingCodesTest.java`

Schema `V1__shipping_schema.sql`:
```sql
CREATE TABLE courier (
    id           UUID PRIMARY KEY,
    name         TEXT NOT NULL,
    api_key_hash TEXT NOT NULL UNIQUE,
    key_hint     TEXT NOT NULL,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE shipment (
    id              UUID PRIMARY KEY,
    tracking_code   TEXT NOT NULL UNIQUE,
    order_id        UUID NOT NULL,
    seller_id       UUID NOT NULL,
    seller_name     TEXT NOT NULL,
    recipient       TEXT NOT NULL,
    street TEXT NOT NULL, number TEXT NOT NULL, complement TEXT, district TEXT NOT NULL,
    city TEXT NOT NULL, state CHAR(2) NOT NULL, postal_code CHAR(8) NOT NULL,
    items           JSONB NOT NULL,
    status          TEXT NOT NULL CHECK (status IN ('READY_FOR_PICKUP','ASSIGNED','PICKED_UP','DELIVERED','DELIVERY_FAILED')),
    courier_id      UUID REFERENCES courier (id),
    failure_reason  TEXT,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (order_id, seller_id)
);
CREATE INDEX shipment_ready_idx ON shipment (created_at) WHERE status = 'READY_FOR_PICKUP';
CREATE INDEX shipment_courier_idx ON shipment (courier_id) WHERE status IN ('ASSIGNED','PICKED_UP');
CREATE TABLE shipment_event (
    id          BIGSERIAL PRIMARY KEY,
    shipment_id UUID NOT NULL REFERENCES shipment (id),
    status      TEXT NOT NULL,
    note        TEXT,
    occurred_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE courier_position (
    shipment_id UUID NOT NULL REFERENCES shipment (id),
    recorded_at TIMESTAMPTZ NOT NULL,
    lat         DOUBLE PRECISION NOT NULL CHECK (lat BETWEEN -90 AND 90),
    lng         DOUBLE PRECISION NOT NULL CHECK (lng BETWEEN -180 AND 180),
    accuracy_m  REAL CHECK (accuracy_m >= 0),
    received_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (shipment_id, recorded_at)
);
```
Plus the starter's tables, copied verbatim.

**Interfaces:**
- `enum ShipmentStatus { READY_FOR_PICKUP, ASSIGNED, PICKED_UP, DELIVERED, DELIVERY_FAILED }`.
- `TrackingCodes.generate(): String`: `BL` plus 10 characters from `23456789ABCDEFGHJKLMNPQRSTUVWXYZ` (no 0/O/1/I), using `SecureRandom`. `TrackingCodes.looksValid(String)` checks `^BL[2-9A-HJ-NP-Z]{10}$`.
- `ShipmentCreator.create(OrderConfirmed event): int` creates one shipment per package in one transaction, with `INSERT … ON CONFLICT (order_id, seller_id) DO NOTHING`, plus a `READY_FOR_PICKUP` `shipment_event` for each row actually inserted. It returns the count inserted. A tracking-code collision (unique violation on `tracking_code`) is retried with a new code, up to 3 times.
- `OrderConfirmedListener`: `@KafkaListener(topics = "balaio.orders.v1", groupId = "shipping")`. It ignores records whose `message-type` is not `order.confirmed`. In one `TransactionTemplate` it runs `inbox.firstDelivery("shipping", messageId)` → `creator.create(...)`. A payload that fails to parse or validate (null address, no packages, blank fields) throws `MalformedEventException`.
- Error handler bean: `DefaultErrorHandler(new FixedBackOff(2000, FixedBackOff.UNLIMITED_ATTEMPTS))` with `addNotRetryableExceptions(MalformedEventException.class)`. A malformed event is logged at ERROR with its offset and skipped. Any other failure (DB down) retries forever and never skips.
- application.yml: port settings like orders; `spring.kafka.bootstrap-servers: ${SHIPPING_KAFKA_BOOTSTRAP:localhost:9092}`, `consumer.auto-offset-reset: earliest`, `consumer.enable-auto-commit: false` (Spring default AckMode BATCH after the listener returns), `reliability.outbox.relay.enabled: false`, datasource `${SHIPPING_DB_URL:jdbc:postgresql://localhost:5434/shipping}`, `shipping.admin-token: ${SHIPPING_ADMIN_TOKEN:}`.

- [ ] **Step 1: Failing tests.** Each test sends records with its own `KafkaTemplate<String,String>`, setting the `message-id` and `message-type` headers, and uses the Task 4 payload shape.
  - `TrackingCodesTest.formatAndAlphabet`: 1000 generated codes match `looksValid`, and none contains 0, O, 1 or I.
  - `ShipmentCreationTest.onePackagePerSeller`: an event with 2 packages → within 10 s two shipments for the order, both `READY_FOR_PICKUP`, distinct codes, items stored.
  - `duplicateDeliveryCreatesOnce`: the same record (same message-id) sent twice, then a third time with a new message-id and the same order → still 2 shipments, and each has exactly one `shipment_event`.
  - `malformedEventIsSkipped`: an event with `shippingAddress: null`, then a valid one → the valid one is processed (the consumer did not get stuck).
  - `otherTypesAreIgnored`: type `order.cancelled` → no shipment.
- [ ] **Step 2:** Run `./gradlew :services:shipping:test`. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run. Expected: PASS.
- [ ] **Step 5:** Commit `feat(shipping): shipments created from order.confirmed, deduplicated with the inbox`.

### Task 6: Couriers and the delivery workflow

**Files:**
- Create: `courier/*` (see File Structure), `db/seed/R__sample_courier.sql`
- Test: `courier/CourierFlowTest.java`, `courier/AdminCourierTest.java`

**Interfaces:**
- Keys: `ck_test_` plus 32 alphanumerics, stored as SHA-256 hex (copy the catalog's `ApiKeys` approach into `CourierKeys`). `CourierAuthInterceptor` on `/courier/**` resolves `Authorization: Bearer ck_test_…` into a `Courier` request attribute, or answers 401 `unauthenticated`. `AdminAuthInterceptor` on `/admin/**` follows the orders pattern (404 when the token is empty).
- `POST /admin/couriers` `{"name": ≤80}` → 201 `{"id","name","apiKey","keyHint"}`. The key is shown only here.
- Seed: courier `00000000-0000-4000-c000-000000000001`, "João Entregador (sample)", key `ck_test_SampleCourierJoaoSandbox00000001` (hash it during implementation, write the hex into the SQL, and document the key in the README as a sandbox value). `ON CONFLICT DO NOTHING`.
- `ShipmentWorkflow` transitions. Each one is a conditional `UPDATE shipment … WHERE id = :id AND status = :from [AND courier_id = :me]` plus a `shipment_event` and a `TrackingChanged` application event (Task 8), in one transaction. Repeating a transition already done by the same courier returns 200 with the current view and writes nothing.

| Endpoint (courier) | From → To | Errors |
|---|---|---|
| `GET /courier/shipments/available?limit=20` | lists READY_FOR_PICKUP, oldest first: code, seller, district/city, item count | — |
| `GET /courier/shipments` | my ASSIGNED + PICKED_UP | — |
| `POST /courier/shipments/{id}/claim` | READY_FOR_PICKUP → ASSIGNED (courier = me) | 409 `shipment-taken` |
| `POST /courier/shipments/{id}/release` | ASSIGNED(me) → READY_FOR_PICKUP (courier null) | 409 `invalid-transition` |
| `POST /courier/shipments/{id}/pickup` | ASSIGNED(me) → PICKED_UP | 409 `invalid-transition` |
| `POST /courier/shipments/{id}/deliver` | PICKED_UP(me) → DELIVERED | 409 `invalid-transition` |
| `POST /courier/shipments/{id}/fail` `{"reason": RECIPIENT_ABSENT\|ADDRESS_NOT_FOUND\|REFUSED\|DAMAGED}` | PICKED_UP(me) → DELIVERY_FAILED | 409 `invalid-transition` |

  A shipment assigned to another courier answers 404 `not-found` on every endpoint except claim (409 `shipment-taken`), so couriers cannot read each other's work. The courier view `CourierShipmentView` shows the full address, since the courier needs it, plus items and status. The `shipment_event.note` holds the failure reason.

- [ ] **Step 1: Failing tests** (insert shipments through `ShipmentCreator` directly, with a helper in the base class):
  - `AdminCourierTest.createsCourierAndKeyWorks`: create → key matches `ck_test_[A-Za-z0-9]{32}`, and `GET /courier/shipments` with it → 200 `[]`. No token → 401. Wrong key → 401.
  - `CourierFlowTest.happyPath`: claim → ASSIGNED, pickup → PICKED_UP, deliver → DELIVERED. The timeline (`shipment_event`) holds 4 rows in order.
  - `repeatedTransitionIsIdempotent`: claim twice by the same courier → 200 both times, 2 events total (READY + ASSIGNED).
  - `parallelClaimsHaveOneWinner`: 8 couriers claim one shipment at the same time from a thread pool released by a latch → exactly one 200 and seven 409 `shipment-taken`.
  - `othersCannotTouchMyShipment`: courier B's pickup on A's shipment → 404.
  - `illegalTransitions`: deliver before pickup → 409 `invalid-transition`; fail with reason `LOST` → 400 or 422.
  - `releaseReturnsToPool`: claim then release → it appears in `available` again.
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run `./gradlew :services:shipping:test`. Expected: PASS.
- [ ] **Step 5:** Commit `feat(shipping): couriers claim, pick up and deliver shipments`.

### Task 7: Positions and the public tracking API

**Files:**
- Create: `tracking/PositionRepository.java`, `TrackingView.java`, `TrackingViews.java`, `TrackingController.java`; add the positions endpoint to `CourierController`
- Test: `tracking/PositionTest.java`, `tracking/TrackingApiTest.java`

**Interfaces:**
- `POST /courier/shipments/{id}/positions` `{"positions":[{"lat":-25.43,"lng":-49.27,"recordedAt":"…","accuracyM":12.5}]}`, 1–100 per batch. It only works on PICKED_UP shipments assigned to me (otherwise 409 `invalid-transition`, or 404 when the shipment is not mine). Validation: lat in [-90,90], lng in [-180,180], `recordedAt` at most 1 min after the server clock and at most 24 h before it, accuracy ≥ 0 when present. Any invalid point rejects the whole batch with 422 `validation`, and the detail names the index. Inserts use `ON CONFLICT (shipment_id, recorded_at) DO NOTHING`. Response 200 `{"accepted": n, "duplicates": m}`. When the newest `recordedAt` in the batch is newer than the stored latest, it publishes a `TrackingChanged.Position` for that point (Task 8).
- `PositionRepository.latest(UUID shipmentId): Optional<Position>` orders by `recorded_at DESC LIMIT 1`.
- `TrackingView(String trackingCode, String status, String sellerName, Destination destination, List<Item> items, List<Event> timeline, Position currentPosition, Instant updatedAt)`, where `Destination(String city, String state)`. No street, number or recipient, because the code is public. `currentPosition` is set only while PICKED_UP; once delivered or failed it is null, so the trail does not reveal the buyer's home. `Item(String title, int quantity)`, `Event(String status, String note, Instant at)`, `Position(double lat, double lng, Double accuracyM, Instant recordedAt)`.
- `GET /tracking/{code}` → 200 `TrackingView`. A malformed or unknown code → 404 `not-found`.
- `GET /orders/{orderId}/shipments` → 200 `[{"trackingCode","sellerName","status"}]`, empty when the order has none yet (the event may still be in flight). The order id is a capability, as in the orders service.

- [ ] **Step 1: Failing tests:**
  - `PositionTest.acceptsBatchWhileInTransit`: a picked-up shipment, 3 points → `accepted 3`, and the tracking view shows the newest point.
  - `resentAndOutOfOrderBatches`: send [t1,t3], then [t2,t3] → second response `accepted 1, duplicates 1`. Current position is still t3, and the table has 3 rows.
  - `refusedBeforePickupAndAfterDelivery`: assigned (not picked up) → 409; delivered → 409.
  - `invalidPointRejectsBatch`: lat 91 at index 1 → 422 with "positions[1]" in the detail, and nothing stored. `recordedAt` 2 min in the future → 422.
  - `TrackingApiTest.publicViewHidesAddress`: the JSON has no `street`, `number` or `recipient` fields; `destination.city` is set; the timeline is in order.
  - `positionHiddenAfterDelivery`: positions, then deliver → `currentPosition` absent or null.
  - `unknownAndMalformedCodes`: `BL2345678923` unknown → 404; `abc` → 404.
  - `shipmentsByOrder`: 2 packages → 2 entries; random order id → `[]`.
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run. Expected: PASS.
- [ ] **Step 5:** Commit `feat(shipping): courier positions and public tracking`.

### Task 8: Live tracking over WebSocket

**Files:**
- Create: `tracking/TrackingChanged.java` (sealed interface: `Status(UUID shipmentId)`, `Position(UUID shipmentId, TrackingView.Position position)`), `TrackingSessions.java`, `TrackingSocketHandler.java`, `WebSocketConfig.java`
- Test: `tracking/TrackingSocketTest.java`

**Interfaces:**
- Endpoint `ws://host:8422/ws/tracking/{code}`, a plain `TextWebSocketHandler`, allowed origins from `shipping.tracking.allowed-origins` (default `*`; the data is the same as the public GET).
- On connect: a malformed or unknown code closes with status `4404` and reason "unknown tracking code". Otherwise the session is registered under the shipment id and receives `{"type":"snapshot","shipment":<TrackingView>}`.
- `TrackingSessions` listens with `@TransactionalEventListener(phase = AFTER_COMMIT)`. On `Status`, every session of that shipment receives `{"type":"status","shipment":<TrackingView>}`, a fresh view. On `Position`, it sends `{"type":"position","position":{lat,lng,accuracyM,recordedAt}}`. Each session is wrapped in `ConcurrentWebSocketSessionDecorator(session, 5000, 64 * 1024)`, so a slow client cannot block the request thread. If a send fails, the session is closed and removed. When a shipment reaches DELIVERED or DELIVERY_FAILED, the final status message goes out and its sessions are closed with 1000.
- Javadoc and ADR 0008 state the limit: the registry is per instance, so more than one shipping instance needs a broadcast channel (Redis pub/sub or a Kafka topic with one group per instance).

- [ ] **Step 1: Failing tests** with `StandardWebSocketClient` and a `BlockingQueue<String>` handler:
  - `snapshotOnConnect`: the first message has type `snapshot` and the right code and status.
  - `pushesStatusAndPositions`: connect, then claim, pickup and post one position over HTTP → receive `status` (ASSIGNED), `status` (PICKED_UP) and `position` with that lat, in that order, within 5 s each.
  - `closesAfterDelivery`: deliver → the last message is `status` DELIVERED, then the session closes with 1000.
  - `unknownCodeCloses4404`.
  - `olderPositionIsNotPushed`: post t2, then t1 → only one `position` message.
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run `./gradlew build`. Expected: everything PASSES.
- [ ] **Step 5:** Commit `feat(shipping): live tracking over WebSocket`.

### Task 9: Compose, ADRs and docs

**Files:**
- Modify: `compose.yaml`, `README.md`, `docs/how-it-works.pt-BR.md`, `docs/adr/0005-order-saga.md` (one line: stock stays, see 0006), `.github/workflows/ci.yml` (comment: Kafka too)
- Create: `docs/adr/0006-inventory-stays-in-orders.md`, `0007-order-events-over-kafka.md`, `0008-shipments-and-live-tracking.md`

compose additions:
- `kafka`: `apache/kafka:3.9.1`, KRaft single broker, the listener config and healthcheck from the starter's `compose.yaml`, no host port.
- `orders`: `ORDERS_KAFKA_BOOTSTRAP: kafka:9092`. It depends on kafka `service_started`, not healthy, because the outbox lets orders run without Kafka.
- `shipping-postgres` (db `shipping`, volume `shipping-postgres-data`) and `shipping` (port `${SHIPPING_PORT:-8422}:8080`, `SHIPPING_KAFKA_BOOTSTRAP`, `SHIPPING_ADMIN_TOKEN: sandbox-admin-token`, Flyway seed location, healthcheck like orders; depends on shipping-postgres healthy and kafka healthy).

ADRs, in the existing format:
- **0006:** stock and reservations stay in the orders database. The atomic reserve-with-order is the strongest guarantee, and a separate service would add a distributed reservation with its own TTL race and nothing gained at this scale. It also covers the ledger, and why delta adjustments: an absolute set races with checkouts. When to split: when a second writer of stock appears (warehouse feed) or orders needs to scale apart from stock.
- **0007:** the vendored starter (same reasoning as ADR 0004), outbox → Kafka `balaio.orders.v1`, at-least-once, inbox plus a unique key on the consumer, per-key ordering with a single relay, why Kafka now (the first cross-service event, with later consumers expected: Assist, notifications), and that orders keeps working with Kafka down.
- **0008:** one shipment per seller, the status machine, claims as conditional updates, positions keyed by `recorded_at` (idempotent, out-of-order safe), the privacy of the public view, the WebSocket message protocol, after-commit pushes, the single-instance limit and how to lift it.

README: a new "Shipping and tracking" section with a curl walkthrough from a confirmed order: `GET /orders/{id}/shipments` on 8422, claim/pickup with the sample courier key, a positions post, `websocat ws://127.0.0.1:8422/ws/tracking/<code>` (or any WebSocket client), deliver. Stock ledger curls. The sample courier key is listed as a sandbox value. Architecture list updated. The study guide gets a Portuguese section on the same flow.

- [ ] **Step 1:** Write compose changes and run `docker compose config -q`. Expected: no output.
- [ ] **Step 2:** `docker compose up -d --build`, then wait for healthy (`docker compose ps`). Start Vintém from a clean export of its `main` as in M2 (`git -C ../vintem archive main | tar -x -C <tmpdir>` and its compose), place an order, and pay by card. Verify: a shipment appears within ~5 s; a WebSocket client receives a snapshot, status changes and a position; the public view has no street. Then `docker compose stop kafka`, pay another order → CONFIRMED and an `outbox_message` row unpublished; `docker compose start kafka` → a shipment appears. Record the results for the PR.
- [ ] **Step 3:** `docker compose down` (balaio and the Vintém export). Expected: clean.
- [ ] **Step 4:** Write the ADRs, README and study guide.
- [ ] **Step 5:** Run `./gradlew clean build`. Expected: PASS.
- [ ] **Step 6:** Commit `feat: shipping in compose, ADRs 0006–0008 and docs`.
