# 0017 - Orders, shipments, stock and invoices react to refunds made in Vintém

- Status: proposed
- Date: 2026-12-07

## Context and problem

Refunds happen outside Balaio. An operator refunds a payment in Vintém's dashboard, through its API,
or through Prosa's copilot, which calls Vintém. Running the whole journey on 2026-12-07 showed what
followed: Vintém said `REFUNDED`, but the order stayed `CONFIRMED`, its Talão invoices stayed
`AUTHORIZED`, and the package kept going. Balaio only refunded payments itself, for orders it had
already cancelled (ADR 0005).

A refund touches four owners: the order and its stock (orders), the packages (shipping), the invoices
(orders, through Talão), and the courier in the middle of a route. Vintém's webhook is optional
(ADR 0005), so Balaio may never be told.

## Considered options

- **Orders calls shipping and Talão synchronously when it sees the refund.** Shipping or Talão being
  down would block recording the refund, and a crash between the calls would leave half of it done.
- **Each service polls Vintém.** Shipping would need Vintém credentials and would have to map
  payments to orders.
- **Orders records the refund and publishes `order.refunded`. Shipping and invoicing react, and
  shipping tells orders which packages never left.** This is the same outbox → Kafka → consumer path
  that `order.confirmed` already uses (ADR 0008, ADR 0016).

## Decision

The third option.

**Seeing the refund.** The saga (`OrderSaga.apply`) records Vintém's `refundedMinor` on the order
that the payment paid (`customer_order.refunded_minor`), whether it learns it from the webhook
(`payment.refunded`) or from a read. A full refund (`REFUNDED` in Vintém) moves the order to
`REFUNDED` and queues `order.refunded` in the same transaction. A partial refund
(`PARTIALLY_REFUNDED`) only records the amount, and the order stays `CONFIRMED`. The amount never
goes down, so an older event arriving late changes nothing. A payment whose refund is seen before
its "paid" event first confirms the order, then refunds it. Refunds Balaio makes itself (a late Pix
on a cancelled order, a second payment on a paid order) are not the paying attempt and never touch
the order.

**Without a webhook.** The reconciler keeps reading a confirmed order's payment. It reads it again
after a tenth of the payment's age, at least 1 minute and at most 6 hours apart, and stops 30 days
after the payment or once the order is `REFUNDED`. The schedule is `customer_order.refund_check_at`,
with its own leased sweep. Attempts keep their own schedule, so refund checks never crowd out live
payments in the reconciler's batch. Migration V5 schedules the orders confirmed in the last 30 days.

**A refunded order is closed.** Paying it or cancelling it answers `409 order-refunded`. A payment
that lands on it later is refunded, as on a confirmed order.

**Packages (shipping, group `shipping`).** `order.refunded` arrives on the same topic and with the
same key as `order.confirmed`, so it is processed after the shipments exist. Each shipment of the
order is locked in id order, then:

- `READY_FOR_PICKUP` or `ASSIGNED` → `CANCELLED` (final). The timeline gets a `CANCELLED` line with
  the note `ORDER_REFUNDED`, and shipping's outbox, now relayed, publishes `shipment.cancelled` on
  `balaio.shipments.v1`. The courier keeps the package: it stays in their list as cancelled for
  24 hours, and a pickup or give-back answers `409 invalid-transition`.
- `PICKED_UP`, `DELIVERED` or `DELIVERY_FAILED` → `return_to_seller = true`, with a timeline line
  noted `RETURN_TO_SELLER`. The status does not change.

A courier step that races with the refund either commits first (the package is flagged) or waits for
the lock and finds the package cancelled. The inbox drops redelivered records. The conditional
updates make the same refund under another message id a no-op.

**Stock (orders, group `restock`).** `shipment.cancelled` puts that seller's units of the order back
on sale. The units are taken from orders' own reservations, not from the event. The reservations move
from `COMMITTED` to `RELEASED`, with one `RETURNED` movement each in the stock ledger. That happens
once, and only for a `REFUNDED` order. Units of a package that left the seller are not restocked.
The seller restocks them by hand when they get the package back (`POST /admin/stock/…/adjustments`).

**Invoices (orders, group `invoicing`).** The invoicing consumer also handles `order.refunded`. Each
`AUTHORIZED` invoice is cancelled through Talão (`POST /invoices/{id}/cancellation`, reason "Order
refunded to the buyer") → `CANCELLED`. If Talão refuses, the invoice becomes `RETURN_REQUIRED` with
Talão's explanation: past its 24-hour window (`422 cancellation-window-closed`), or for any other
refusal. The seller then owes a return invoice (nota de devolução), which Balaio does not issue. A
`409 invoice-not-cancellable` for an invoice Talão already shows as `CANCELLED` (cancelled by hand,
or by us before a crash) is recorded as `CANCELLED`. Talão down is retried every 2 s, like issuing.
Only `AUTHORIZED` rows are touched, so a redelivery calls Talão for nothing. If the refund is recorded
before `order.confirmed` is read (invoicing lagging, or Talão down), no invoice is issued: each seller
gets a `SKIPPED` row with reason `ORDER_REFUNDED`.

**What people see.** `GET /orders/{id}` and `GET /seller/orders` carry `refundedMinor`. The order
page shows the refunded amount under the total, a notice on a full refund, cancelled packages, a
"goes back to the seller" notice on flagged ones, and the invoices' new states. The seller's order
list has a Refunded filter, shows the refunded amount and says when a package is coming back. The
courier app shows a cancelled package with no actions and a note not to pick it up. A flagged one
tells the courier to bring it back to the seller.

The Kafka error handler in orders is now one bean shared by both consumers: a malformed record is
skipped, and anything else is retried every 2 s.

## Consequences

- A refund in Vintém reaches the order within a second with webhooks, and within a minute (recent
  orders) to six hours (old ones) without. A refund made more than 30 days after the payment is not
  seen without a webhook.
- Polling costs one Vintém read per confirmed order per check. At the sandbox's volume that is
  nothing. With many orders, webhooks become required and the sweep a safety net with a longer
  interval.
- Returns are not modelled. A flagged package keeps its status machine. The courier app still
  offers "Mark delivered", and nothing records the package reaching the seller. A return flow (a
  `RETURNING` status, a pickup at the buyer's door) is future work.
- The seller sees the refund of the whole order, not of their part. Vintém refunds the order's one
  payment (ADR 0005: one merchant, no split).
- A partial refund changes nothing but the amount: no stock, shipment or invoice reacts. Which items
  a partial refund covers is not known (Vintém refunds an amount).
- `RETURN_REQUIRED` is final here. Issuing the return invoice is the seller's job, outside Balaio.
