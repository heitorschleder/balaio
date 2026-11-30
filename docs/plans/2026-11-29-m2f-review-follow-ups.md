# M2F Review Follow-ups (balaio#2) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make the orders reconciler survive one bad order, stop it from creating Pix charges for cancelled orders, refund a late capture in the same request, and close the same-key-resend vs abandon race.

**Architecture:** All changes live in `services/orders` (`payment/` and `inventory/`). The reconciler isolates each order/attempt in its own try/catch; stock release pre-locks stock rows in `product_id` order like checkout. Pix recovery on a cancelled order searches by description instead of creating. `runNextAction` follows the saga for up to two vintem calls. A resend touches the attempt (`updated_at`, next check pushed by the request grace) and `saga.fail` only fails an attempt untouched since the reconciler read it.

**Tech Stack:** Java 21, Spring Boot 3, JdbcClient, Postgres 16 (Testcontainers), in-memory `FakeVintem`.

**Spec:** `docs/superpowers/plans/2026-11-29-roadmap-backlog.md` → item M2F.

## Global Constraints

- Repo `balaio`, branch `m2f-review-follow-ups` from `main`. One PR titled `[M2F] …`.
- Commits end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- No API or schema changes (`payment_attempt.updated_at` already exists).
- balaio#3 (M3) is open and rewrites `StockRepository.release` as a CTE with a stock ledger; keep the release change a separate statement before the existing one so the merge is trivial.

## Review Focus

- A poison expired order that throws every pass must not make `ReconcilerJob` spin: count only orders actually cancelled (Task 1 test asserts `runOnce` return value).
- Pix code must never show on a cancelled order, also for a charge found by description (Task 2 test checks `GET /orders/{id}` has no `payment.pix`).
- A late capture refund must not loop forever: max two vintem calls per `runNextAction` (Task 3).
- A resend after the reconciler already failed the attempt still reopens it (existing `cardThatNeverReachedVintemFreesTheOrder` stays green).
- A resend's touch must not delay a still-open attempt's next check past `REQUEST_GRACE` (Task 4 touch sets exactly `now() + grace`).

---

### Task 1: Reconciler pass survives one bad order; release locks stock in product order

**Files:**
- Modify: `services/orders/src/main/java/dev/balaio/orders/payment/Reconciler.java` (`runOnce`)
- Modify: `services/orders/src/main/java/dev/balaio/orders/inventory/StockRepository.java` (`release`)
- Test: `services/orders/src/test/java/dev/balaio/orders/payment/ReconcilerIsolationTest.java` (new)

- [ ] **Step 1: Failing tests**
  - `oneOrderWhoseCancelThrowsDoesNotStopThePass`: order A (poison) and order B with a card attempt left AUTHORIZED (`failCaptures(true)` then `false`). Install a test trigger `BEFORE UPDATE ON customer_order` that raises when `NEW.id = A AND NEW.status = 'CANCELLED'`; expire A; `makeChecksDue`; `runOnce()` → no exception, B is `CONFIRMED`, A still `AWAITING_PAYMENT`; a second `runOnce()` returns 0 (the poison is not counted). Drop trigger in `finally`.
  - `releaseLocksStockRowsInProductOrder`: order with two products P_low < P_high whose stock rows are inserted high first; in another tx lock P_low `FOR UPDATE`; run `saga.cancel(order, EXPIRED)` in a thread; then from a third connection `SELECT … WHERE product_id = P_high FOR UPDATE NOWAIT` succeeds (release has not touched P_high while waiting on P_low). Release the first lock; cancel completes.
- [ ] **Step 2: Run** `./gradlew :services:orders:test --tests '*ReconcilerIsolationTest'` → first test FAILS.
- [ ] **Step 3: Implement**
  - `runOnce`: each `saga.cancel` in try/catch `RuntimeException` → `log.error`, continue, `handled++` only on success. Each `reconcile` catches `Unavailable | VintemApiException` as now (warn) plus any other `RuntimeException` (error) → `recordError` with the same backoff.
  - `release`: before the existing statement, `SELECT s.product_id FROM stock s WHERE s.product_id IN (SELECT product_id FROM reservation WHERE order_id = :o AND status = 'RESERVED') ORDER BY s.product_id FOR UPDATE`.
- [ ] **Step 4: Run** the orders suite → PASS.
- [ ] **Step 5: Commit** `fix(orders): one bad order no longer aborts a reconciler pass`.

### Task 2: No new Pix charge for a cancelled order

**Files:**
- Modify: `Reconciler.java` (`reconcile`), `services/orders/src/main/java/dev/balaio/orders/order/OrderViews.java`
- Test: `services/orders/src/test/java/dev/balaio/orders/payment/PaymentRecoveryTest.java`

- [ ] **Step 1: Failing tests**
  - `pixForACancelledOrderIsNotCreatedAgain`: vintem down; pay pix → 503; expire order; `runOnce` (cancels); vintem up; set `created_at` 1 min back; `makeChecksDue`; `runOnce` → `createdPayments() == 0`, attempt `FAILED`, order view has no `payment.pix`.
  - `pixThatLandedBeforeTheOrderWasCancelledIsFoundNotCreated`: `dropResponses(2)`; pay pix → 503 (charge exists in vintem); expire; `runOnce`; `makeChecksDue`; `runOnce` → `createdPayments() == 1`, attempt `PIX_PENDING` with vintem id set, order view has no `payment.pix`; then `VINTEM.payPix(id)`; `makeChecksDue`; `runOnce` → one refund of the full amount.
- [ ] **Step 2: Run** → FAIL.
- [ ] **Step 3: Implement** in `reconcile`: read the order once; Pix with order `CANCELLED` goes through the card path (`findByDescription` → `apply`; else fail after `REQUEST_GRACE`). `OrderViews`: `pix` only when the order is open and the attempt is `PIX_PENDING`.
- [ ] **Step 4: Run** orders suite → PASS.
- [ ] **Step 5: Commit** `fix(orders): look up, never create, the Pix charge of a cancelled order`.

### Task 3: A capture that lands after expiry is refunded in the same request

**Files:** Modify `services/orders/src/main/java/dev/balaio/orders/payment/PaymentService.java` (`runNextAction`); Test `ExpiryTest.java`.

- [ ] **Step 1: Failing test** `captureAfterExpiryIsRefundedAtOnce`: `failCaptures(true)`; pay card → 202 AUTHORIZED; expire; `saga.cancel(order, EXPIRED)`; `failCaptures(false)`; `payments.runNextAction(attemptId, NextAction.CAPTURE, VINTEM.all().getFirst())` → `refunds().size() == 1`, attempt `REFUNDED`.
- [ ] **Step 2: Run** → FAIL (refund waits for the reconciler).
- [ ] **Step 3: Implement**: `static final int MAX_CALLS = 2`; loop performing `next`, `next = saga.apply(attemptId, result)`, `payment = result`, until `NONE` or two calls made. Failure handling unchanged.
- [ ] **Step 4: Run** orders suite → PASS.
- [ ] **Step 5: Commit** `fix(orders): refund a late capture in the same request`.

### Task 4: A same-key resend wins over the reconciler's abandon

**Files:**
- Modify: `PaymentAttempt.java` (add `Instant updatedAt` last), `AttemptRepository.java` (`COLUMNS`, new `touch(UUID id)`), `PaymentService.java` (`startOrResume`), `OrderSaga.java` (`fail(UUID, String, Instant readAt)`), `Reconciler.java`
- Test helper: `FakeVintem.pause(String method, String path)` → `Gate` with `awaitArrived()` / `release()`; the handler blocks a matching request before processing it.
- Test: `PaymentRecoveryTest.java`

- [ ] **Step 1: Failing test** `resendDuringAbandonWins`: vintem down; pay card k1 → 503; vintem up; `created_at` 3 min back; `makeChecksDue`. `listGate = pause("GET", "/payments")`, `createGate = pause("POST", "/payments/card")`. Thread R: `runOnce()`. `listGate.awaitArrived()`. Thread B: `pay(k1, card)`. `createGate.awaitArrived()`. `listGate.release()`; join R. `createGate.release()`; join B → 200, order `CONFIRMED`, `voids() == 0`, `createdPayments() == 1`.
- [ ] **Step 2: Run** → FAIL (B gets 422, voids 1).
- [ ] **Step 3: Implement**
  - `touch`: `UPDATE payment_attempt SET updated_at = now(), next_check_at = now() + grace WHERE id = :id AND status = 'SUBMITTED'`; called by `startOrResume` when resuming a `SUBMITTED` attempt.
  - `saga.fail(attemptId, reason, readAt)`: after the lock, skip if `readAt != null && attempt.updatedAt().isAfter(readAt)`. `fail(id, reason)` delegates with `null` (vintem's 4xx refusal path).
  - Reconciler passes the claimed attempt's `updatedAt()`.
- [ ] **Step 4: Run** orders suite → PASS.
- [ ] **Step 5: Commit** `fix(orders): a same-key resend is not failed under the buyer by the reconciler`.

### Task 5: Docs

- [ ] ADR 0005: one paragraph per behaviour (pass isolation, cancelled-order Pix lookup, two-call follow-through, resend vs abandon). Commit `docs: ADR 0005 notes for the M2F follow-ups`.
