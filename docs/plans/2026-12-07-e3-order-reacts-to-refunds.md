# E3 — The order reacts to refunds Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** When Vintém refunds a Balaio order's payment (from Prosa, the Vintém dashboard or the API), the order, its stock, its shipments and its Talão invoices follow.

**Architecture:** Orders learns about refunds through the existing saga (`OrderSaga.apply`), fed by the Vintém webhook and by the reconciler, which now keeps polling a confirmed order's payment on a slowing schedule. A full refund moves the order to `REFUNDED` and queues `order.refunded` in the outbox. Two consumers react, both on `balaio.orders.v1` and therefore after `order.confirmed` of the same order (same key, same partition): shipping cancels packages not picked up yet and flags the rest "return to seller"; orders' invoicing consumer cancels each AUTHORIZED invoice through Talão or records that a return invoice is needed. Each cancelled package becomes `shipment.cancelled` on a new topic `balaio.shipments.v1` (shipping's outbox, relay switched on), and orders puts that seller's units back on sale. A partial refund only updates `refunded_minor`.

**Tech Stack:** Java 21, Spring Boot, JdbcClient, Flyway, spring-kafka, vendored reliability starter (outbox/inbox), Testcontainers; Next.js web app (trama design system, lucide icons, vitest); Expo courier app (jest).

**Spec:** `docs/superpowers/plans/2026-11-29-roadmap-backlog.md` item E3 (control repo).

## Global Constraints

- Public text (code, ADR, README, UI copy, commits) in English; `docs/how-it-works.pt-BR.md` in Portuguese.
- Every commit ends with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- Record the decision as `docs/adr/0017-orders-react-to-refunds.md` (MADR, like 0016).
- Talão cancel API: `POST /invoices/{id}/cancellation` body `{"reason": …}` 15–255 chars; `409 invoice-not-cancellable`, `422 cancellation-window-closed` (more than 24 h since authorization). Talão needs no change.
- Icons: lucide only, next to a label. No emoji.
- Full suites: `./gradlew build` at the repo root; `npm test` + `npm run lint` + `npx tsc --noEmit` in `apps/web` and `apps/courier`.

## Review Focus

1. Refund webhook arrives before Balaio ever saw the payment as paid (Pix paid + refunded quickly, webhooks out of order): `apply` with REFUNDED on an open order must confirm then refund, not leave the order PAYMENT_PENDING with a refunded payment. Test in Task 1 (`refundSeenBeforePaidConfirmsThenRefunds`).
2. Two partial refunds then the rest: refunded amount grows 1000 → 2500 → total, order REFUNDED only at the last one, `order.refunded` queued exactly once. Test in Task 1.
3. Courier picks up while the refund is processed: cancel is conditional on status; a shipment picked up in between gets the return flag, never both. Test in Task 3 (`pickupBeforeRefundFlagsReturn`).
4. Redelivered `order.refunded` / `shipment.cancelled`: no second Talão call for a row already CANCELLED, no double restock. Tests in Tasks 3, 4, 5.
5. A refund of a payment Balaio itself refunded (late Pix on a cancelled order, second payment of a paid order) must not touch the order. Test in Task 1 (`balaioOwnRefundOfLatePixLeavesCancelledOrder`).

---

### Task 1: Orders records refunds (saga, schema, event, polling)

**Files:**
- Create: `services/orders/src/main/resources/db/migration/V5__refunds.sql`
- Modify: `order/OrderStatus.java`, `order/Order.java`, `order/OrderRepository.java`, `order/OrderEvents.java`, `payment/OrderSaga.java`, `payment/AttemptStatus.java` (doc only)
- Test: `services/orders/src/test/java/dev/balaio/orders/payment/RefundTest.java` (+ `FakeVintem` gains `refund(paymentId, amount)` to change a stored payment)

**Interfaces:**
- Produces: `OrderStatus.REFUNDED`; `Order.refundedMinor()` (long); `OrderRepository.recordRefund(UUID orderId, long refundedMinor, boolean full)`; `OrderEvents.ORDER_REFUNDED = "order.refunded"`, `OrderEvents.refunded(UUID orderId)` with payload `record OrderRefunded(UUID orderId, Instant refundedAt, long refundedMinor)`.

V5: `customer_order.status` CHECK adds `REFUNDED`; `customer_order.refunded_minor BIGINT NOT NULL DEFAULT 0`; `order_invoice.status` CHECK adds `CANCELLED`, `RETURN_REQUIRED`; `stock_movement.kind` CHECK adds `RETURNED`; backfill `next_check_at = now()` for SUCCEEDED current attempts of CONFIRMED orders created in the last 30 days.

Saga rules (in `apply`, under the existing locks):
- `map`: `PARTIALLY_REFUNDED` → `SUCCEEDED` (was REFUNDED); `REFUNDED` stays REFUNDED. A partly refunded payment is still a sale; for a cancelled order the REFUND action refunds what is left (`captured - refunded`, already the formula).
- When the attempt is the order's current attempt and the payment's `capturedMinor > 0`: if the order is open and the payment shows money taken (SUCCEEDED or REFUNDED observed), confirm it first as today. Then if the order is CONFIRMED and `payment.refundedMinor() > order.refundedMinor()`: `recordRefund(orderId, refunded, refunded >= capturedMinor)`; a full one sets status REFUNDED and calls `events.refunded(orderId)`.
- Polling: `nextCheck` for SUCCEEDED with NONE on the current attempt of a CONFIRMED order = `clamp(age/10, 1 min, 6 h)` where age = now − attempt.createdAt; null once age > 30 days or the order is REFUNDED. Needs `Clock` in `OrderSaga`.

- [ ] Step 1: Tests in `RefundTest` (Testcontainers base, FakeVintem): `fullRefundMovesOrderToRefundedAndQueuesEvent` (pay Pix via fake, confirm, fake refunds all, `reconciler.runOnce()` after due → status REFUNDED, `refunded_minor` = total, one outbox row type `order.refunded` with `refundedMinor` = total); `partialRefundsAccumulateThenFull` (1000, 2500 via webhook POST, order stays CONFIRMED with 2500, then rest → REFUNDED, exactly one `order.refunded`); `refundSeenBeforePaidConfirmsThenRefunds`; `balaioOwnRefundOfLatePixLeavesCancelledOrder` (order CANCELLED, refunded_minor 0, no `order.refunded`); `confirmedOrderIsPolledForRefunds` (after confirm, attempt `next_check_at` ≈ now+1 min; 31-day-old attempt → null).
- [ ] Step 2: Run `./gradlew :services:orders:test --tests '*RefundTest*'` — FAIL.
- [ ] Step 3: Implement migration, enum, repository, event, saga.
- [ ] Step 4: Run the test class, then `./gradlew :services:orders:test` — PASS (existing saga tests unchanged).
- [ ] Step 5: Commit `orders: record refunds of confirmed orders (E3)`.

### Task 2: Order and seller views show refunds

**Files:**
- Modify: `order/OrderView.java` (`Long refundedMinor`, null when 0), `order/OrderViews.java` (invoices for CONFIRMED and REFUNDED), `seller/SellerOrderView.java` + `seller/SellerOrders.java` (`Long refundedMinor`, order-level), invoice status doc.
- Test: extend `RefundTest` with `orderViewShowsRefundedAmount`, `SellerOrdersTest.refundedOrderShowsStatusAndAmount` (filter `status=REFUNDED` works).

- [ ] Steps: failing tests → implement → pass → commit `orders: order and seller views show refunds`.

### Task 3: Shipping cancels or flags packages on `order.refunded`

**Files:**
- Create: `services/shipping/src/main/resources/db/migration/V2__refunds.sql` (status CHECK adds `CANCELLED`; `return_to_seller BOOLEAN NOT NULL DEFAULT false`), `shipment/OrderRefundedListener.java`, `shipment/RefundHandler.java`
- Modify: `ShipmentStatus` (`CANCELLED`, `finished()` true), `Shipment` (+`returnToSeller`), `ShipmentRepository` (`cancel(id)`, `flagReturn(id)`, `activeFor` also returns the courier's CANCELLED shipments updated in the last 24 h), `TrackingView` (+`Boolean returnToSeller`, null when false), `CourierController.CourierShipment` (+`boolean returnToSeller`), `application.yml` (relay enabled, producer settings copied from orders), `OrderConfirmedListener` (one listener method dispatching both types, keeps group `shipping`).
- Test: `services/shipping/src/test/java/dev/balaio/shipping/shipment/RefundHandlingTest.java`

**Interfaces:**
- Produces: topic `balaio.shipments.v1`, type `shipment.cancelled`, key = orderId, payload `record ShipmentCancelled(UUID shipmentId, UUID orderId, UUID sellerId, Instant cancelledAt)`.

Rules: lock each shipment of the order (`FOR UPDATE`, ordered by id). READY_FOR_PICKUP/ASSIGNED → CANCELLED (courier kept), timeline row `CANCELLED` with note `ORDER_REFUNDED`, outbox `shipment.cancelled`, `TrackingChanged.Status`. PICKED_UP/DELIVERED/DELIVERY_FAILED and not flagged → `return_to_seller = true`, timeline row with the current status and note `RETURN_TO_SELLER`, `TrackingChanged.Status`. Already CANCELLED or flagged → nothing. Inbox (`firstDelivery`) on the message id. Courier steps on a CANCELLED shipment answer the existing `409 invalid-transition`.

- [ ] Step 1: Tests `refundCancelsPackagesNotPickedUp` (two sellers, one READY one ASSIGNED → both CANCELLED, two outbox rows, tracking timeline ends `CANCELLED`), `pickupBeforeRefundFlagsReturn`, `deliveredPackageIsFlaggedNotCancelled`, `redeliveredRefundChangesNothing`, `courierSeesCancelledShipmentAndCannotPickItUp` (`GET /courier/shipments` lists it with status CANCELLED; `POST pickup` → 409).
- [ ] Step 2: Run `./gradlew :services:shipping:test --tests '*RefundHandlingTest*'` — FAIL.
- [ ] Step 3: Implement.
- [ ] Step 4: `./gradlew :services:shipping:test` — PASS.
- [ ] Step 5: Commit `shipping: cancel or flag packages when an order is refunded`.

### Task 4: Orders restocks cancelled packages

**Files:**
- Create: `inventory/ShipmentCancelledListener.java` (group `restock`, topic `balaio.shipments.v1`, only the ids from the event)
- Modify: `StockRepository.returnPackage(UUID orderId, UUID sellerId)`: lock stock rows in product order, flip that seller's COMMITTED reservations to RELEASED, add units back, one `RETURNED` movement each with reason `refund: package cancelled before pickup`. Returns units returned.
- Test: `inventory/RestockTest.java`

- [ ] Steps: tests `cancelledPackageReturnsOnlyThatSellersUnits`, `secondDeliveryReturnsNothing`, `listenerRestocksFromEvent` (publish to Kafka, await) → fail → implement → pass → commit `orders: put a cancelled package's units back on sale`.

### Task 5: Invoicing cancels invoices on `order.refunded`

**Files:**
- Modify: `InvoiceStatus` (+`CANCELLED`, `RETURN_REQUIRED`), `TalaoRefusedException` (+`slug`), `TalaoClient` (`TalaoInvoice cancel(UUID invoiceId, String reason)`, `TalaoInvoice get(UUID invoiceId)`), `OrderConfirmedInvoiceListener` (dispatch `order.refunded` to `InvoiceCanceller`), `InvoiceRepository.markCancelled / markReturnRequired(orderId, sellerId, reason)` (only from AUTHORIZED).
- Create: `invoice/InvoiceCanceller.java`
- Test: `invoice/InvoiceCancellationTest.java`, `FakeTalao` gains the cancellation endpoint with a settable "window closed" set.

Rules: reason sent = `Order refunded to the buyer`. 200 → CANCELLED. 409 `invoice-not-cancellable` → `get`; CANCELLED there → CANCELLED, else RETURN_REQUIRED with detail. Any other Talão refusal (422 window closed included) → RETURN_REQUIRED with Talão's detail. Unavailable → thrown, retried by the error handler. Non-AUTHORIZED rows untouched.

- [ ] Steps: tests `refundCancelsAuthorizedInvoices`, `closedWindowRecordsReturnInvoiceNeeded`, `alreadyCancelledInTalaoIsCancelledHere`, `talaoDownIsRetried`, `redeliveryDoesNotCallTalaoAgain`, `skippedInvoiceIsLeftAlone` → fail → implement → pass → commit `orders: cancel invoices of refunded orders through Talão`.

### Task 6: Web app shows refunds

**Files:**
- Modify: `apps/web/lib/types.ts` (OrderStatus `REFUNDED`, `refundedMinor?`, InvoiceStatus `CANCELLED`/`RETURN_REQUIRED`, ShipmentStatus `CANCELLED`, `returnToSeller?`), `lib/order-status.ts` (`REFUNDED`: "Refunded", tone neutral, icon `Undo2`), `lib/invoices.ts` (`CANCELLED` "Cancelled" `FileX2`/neutral; `RETURN_REQUIRED` "Return invoice needed" warning `FileWarning`; notes), `lib/tracking.ts` (`CANCELLED` label, `isFinished`, `describeEvent` for `ORDER_REFUNDED`/`RETURN_TO_SELLER`), order page (refunded amount row in the summary for partial and full; notice for REFUNDED), seller orders page (refunded amount under the subtotal).
- Test: vitest for the lib changes.

- [ ] Steps: failing vitest → implement → `npm test && npm run lint && npx tsc --noEmit` → screenshots 390/1440 of order page (refunded + partial) and seller orders → commit `web: show refunds on the order and seller pages`.

### Task 7: Courier app shows cancelled and return packages

**Files:** `apps/courier/src/api` types, `ui/StatusChip.tsx` (CANCELLED), `screens/ShipmentScreen.tsx` (CANCELLED: notice "Order refunded. Do not pick this package up." no actions; returnToSeller: notice "Order refunded. Bring this package back to <seller>."), `screens/DeliveriesScreen.tsx` (cancelled rows).
- [ ] Steps: failing jest tests in `ShipmentScreen.test.tsx`/`DeliveriesScreen.test.tsx` → implement → `npm test`, lint, tsc → commit `courier: show cancelled and return-to-seller packages`.

### Task 8: ADR, docs, end-to-end check

- [ ] ADR 0017; README (events table, refund section); `docs/how-it-works.pt-BR.md` paragraph; ADR 0009/0016 consequence lines updated (cancellation now exists).
- [ ] `./gradlew build` green; compose smoke: order paid, refund via Vintém API, order REFUNDED, shipment CANCELLED, stock back, invoice CANCELLED.
- [ ] Commit `docs: ADR 0017 orders react to refunds`.
