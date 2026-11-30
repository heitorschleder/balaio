# Case study: Balaio

Balaio is a multi-seller marketplace sandbox. Sellers list products, shoppers search them and check
out, payment goes through the Vintém payments sandbox, and paid orders become shipments that
couriers deliver while the buyer follows them live. Nothing real is sold. This document explains
the problem, the decisions that hold the system together, how they are tested, and what went wrong
along the way.

For setup and the API, see the [README](../README.md). The Portuguese study guide
([how-it-works.pt-BR.md](how-it-works.pt-BR.md)) covers the same code in more detail.

## The problem

A marketplace sits between three parties that do not share a database: its own stock, a payments
provider reached over HTTP, and the people who ship the goods. Most of the hard parts are about
what happens between them:

- **The last unit sells once.** Ten shoppers checking out the same three units at the same moment
  must produce three orders, not five.
- **A shopper is charged once.** Double clicks, retried requests and lost responses must not turn
  into a second charge. A payment that lands after the order gave up must be undone.
- **A paid order is never lost on its way to shipping.** If the broker or the shipping service is
  down when the order is paid, the shipment still appears later, and only once.
- **Sellers and couriers are isolated.** A seller sees only its own products. A courier sees only
  their own packages. The buyer's street never reaches the public tracking page.

Out of scope: real goods, shopper accounts (cart, order and tracking ids are unguessable
capabilities), and paying each seller their share. Balaio collects every order as one Vintém
merchant.

## What I built

| Part | What it does |
|---|---|
| `services/catalog` | Sellers and API keys, products with optimistic locking, Portuguese search with facets on OpenSearch |
| `services/orders` | Carts, checkout with stock reservations, card and Pix payment through Vintém as a saga, stock ledger, order events |
| `services/shipping` | One shipment per seller from `order.confirmed`, courier claims, GPS positions, public tracking over HTTP and WebSocket |
| `apps/web` | Next.js storefront (search, cart, checkout, payment) and seller dashboard (products) |
| `apps/courier` | React Native app with Expo: claim, pick up, deliver, sandbox GPS, offline position queue |
| `libs/vintem-sdk`, `libs/reliability` | The Vintém Java SDK and our outbox/inbox starter, vendored as source |

Java 21 and Spring Boot 3.5 on the backend, Postgres 16, OpenSearch 2.19, Kafka in KRaft mode.
Everything starts with `docker compose up`. The README has [recorded demos](../README.md#demo) and
[architecture diagrams](../README.md#architecture).

## Decisions that carry the system

### 1. Search is a projection, fed by an outbox, written with external versions

**Context.** Postgres holds the products. Writing to OpenSearch in the request would fail every
product write while OpenSearch is down, and a write that commits in Postgres but not in OpenSearch
would leave the index wrong with nothing to repair it.

**Choice.** Each product write upserts a `search_outbox` row in the same transaction. An indexer
leases due rows with `FOR UPDATE SKIP LOCKED` and commits the lease right away, so no lock is held
during the HTTP call. It reads the product's current state and indexes it with
`version_type=external` and the product's version. A conflict from OpenSearch means a newer version
is already there, and counts as success. The row is deleted only if its `generation` is still the
one the indexer leased, so an edit that lands mid-batch is indexed on the next pass.

**Rejected.** Dual writes, for the reasons above. Change data capture through Debezium and Kafka,
which adds two components to feed one consumer. Postgres full-text search alone, which has no good
answer for typos or facets.

**Consequence.** Search is eventually consistent, within the 500 ms indexer interval. Product pages
read Postgres and are always current. With OpenSearch down, writes keep working, `/search` answers
`503` with `Retry-After`, and the backlog drains when it returns. A dropped index refills itself from
Postgres. [ADR 0003](adr/0003-search-projection.md).

### 2. Checkout is an orchestrated saga with derived idempotency keys and a reconciler

**Context.** An order touches stock (local), the charge (Vintém, over HTTP) and the order itself.
No transaction covers them. Vintém may authorize a card and the response may never arrive. A
capture may fail after the authorization. A Pix charge may be paid after the order expired.

**Choice.** The orders service runs the flow. Checkout reserves stock in the transaction that
creates the order. Each `Idempotency-Key` the shopper sends becomes a payment attempt, and every
call to Vintém uses a key derived from it: `balaio:<attempt>`, then `…:capture`, `…:void`,
`…:refund`. Repeating any call returns Vintém's first answer. No transaction is open during HTTP.
State changes are short transactions, and attempt states only move forward, so a late or repeated
observation changes nothing. A scheduled reconciler finishes what a request left half done: it
retries captures, polls Pix, expires unpaid orders after 15 minutes, and finds lost card payments by
the description it sent (`Balaio order <order> payment <attempt>`), because card data is never stored
and the request cannot be replayed.

**Rejected.** Choreography over Kafka, which spreads one flow across services when Balaio had no
other consumer. Two-phase commit, which Vintém does not take part in, and which would hold locks
across a call to a payment network.

**Consequence.** A double click, a retried request and a lost response all lead to one charge. With
Vintém down, payment answers `503` and the reservation holds until the order expires. Finding a lost
payment by description reads Vintém's list newest first. That is cheap only because it runs within
minutes of the attempt; a lookup by idempotency key would be better, and Vintém's API does not have
one. [ADR 0005](adr/0005-order-saga.md).

### 3. Stock stays in orders, with a movement ledger and delta adjustments

**Context.** The original plan moved stock into its own service. An operator also needed to
receive goods and write off damaged units, and the only tool was an absolute `PUT`. That races with
checkout. The operator reads 10, receives 5 and sends `15`. If a checkout took 2 in between, the 2
reserved units vanish and the product can oversell.

**Choice.** Keep stock in the orders database, so the reservation stays atomic with the order.
Reserving is one `UPDATE stock SET available = available - :q WHERE available >= :q`. Every change
writes a `stock_movement` row in the same transaction, with its kind, delta and the count after it.
Adjustments are deltas with an `Idempotency-Key`, and a write-off can never take reserved units.

**Rejected.** A separate inventory service. The reservation would become a remote call, no longer
atomic with the order. A crash between the two would need an inventory-side TTL that must never
expire before the 15-minute payment window: a second saga, built for scale Balaio does not have.

**Consequence.** Stock answers "why is this 7?" from the ledger. Stock and orders scale together.
The ADR names the point where splitting pays off: a second writer of stock, such as a warehouse
feed. [ADR 0007](adr/0007-inventory-stays-in-orders.md).

### 4. Order events over Kafka, through a vendored outbox and an inbox

**Context.** A paid order has to become shipments in another service. Calling shipping over HTTP
after the commit loses the order if the process dies in between.

**Choice.** The transaction that confirms the order also writes `order.confirmed` to an outbox
table. A relay publishes it to `balaio.orders.v1`, keyed by order id, with a stable `message-id`.
Shipping records that id in an inbox table in the same transaction that creates the shipments, and a
unique key on (order, seller) catches the same order under two ids. A payload that can never be
applied is logged and skipped; any other failure retries every 2 s. The outbox and inbox come from
our own starter (S1), vendored as source so a fresh clone builds without a registry token.

**Rejected.** An HTTP call after the commit, for the reason above. A hand-written outbox in orders,
which would rebuild what the starter already does.

**Consequence.** With Kafka stopped, payment still confirms the order, the event waits in the
outbox, and on compose the shipments appeared about 7 s after the broker came back. Delivery is at
least once, and the inbox makes it effectively once.
[ADR 0008](adr/0008-order-events-over-kafka.md).

### 5. Claims are conditional updates; positions are keyed by device time

**Context.** Two couriers may tap Claim on the same package. Phones lose signal, resend batches and
deliver them out of order. The buyer follows the package from a code printed on the label, without
an account.

**Choice.** Each status step is one `UPDATE … WHERE status = :from AND courier_id = :me`. The courier
whose update touched one row won the claim; the rest get `409 shipment-taken`. Repeating a step
returns the current state, so the app retries instead of guessing. GPS points are keyed by
`(shipment, recorded_at)`, the time the phone recorded them. A resent batch adds nothing, and the
live position is the newest recorded point, not the last one received. The public view shows the
destination city and state, never the street, and no position once the package is delivered. The
courier app queues points on the phone and removes a batch only after the server accepted it.

**Rejected.** A dispatcher that assigns packages, which is logistics this sandbox does not need. STOMP
over the WebSocket, which browsers and React Native would need a client library for.

**Consequence.** Pushes go out after commit, so nobody sees a change that rolled back. Open sockets
live in the memory of one shipping instance; running several needs a broadcast channel between them.
[ADR 0009](adr/0009-shipments-and-live-tracking.md), [ADR 0010](adr/0010-courier-app.md).

## How I know it works

The tests run against real Postgres, OpenSearch and Kafka (Testcontainers). The orders tests use
in-memory fakes of the catalog and of Vintém that can fail on purpose: down, lost responses,
failing captures, a request held mid-flight.

| Claim | Test | What it does |
|---|---|---|
| No oversell | `CheckoutConcurrencyTest.tenBuyersThreeUnits` | 10 parallel checkouts for 3 units: 3 orders, 7 × `409`, stock ends at 0 |
| No lost edit | `ProductConcurrencyTest.parallelUpdatesWithSameVersion` | 10 parallel `PUT`s with the same `If-Match`: one wins, nine get `412` |
| Sellers are isolated | `ProductApiTest.sellersCannotSeeEachOthersProducts` | Another seller's product is `404`, not `403` |
| A stale batch cannot win | `SearchIndexerTest.staleVersionNeverWins`, `SearchIndexerTest.updateDuringFlightSurvives` | An older version arriving later is ignored; an edit during a batch is indexed next pass |
| OpenSearch down | `SearchUnavailableTest` | Search answers `503`, writes still work |
| One charge per click | `CardPaymentTest.doubleClickInParallel` | The same key twice at once: one charge, one capture |
| Lost response | `PaymentRecoveryTest.lostAuthorizeResponseIsFoundByDescription` | Vintém authorizes, the answer is lost; the reconciler finds the payment and completes the order |
| Vintém down | `CardPaymentTest.vintemDownGives503ThenSameKeySucceeds` | `503`, then the same key confirms the order with one charge |
| Late payment undone | `PaymentRecoveryTest.pixThatLandedBeforeTheOrderWasCancelledIsFoundNotCreated`, `ExpiryTest.authorizedAttemptOnExpiredOrderIsVoided` | A Pix paid after the order was cancelled is refunded; a card authorized after expiry is voided |
| One event per paid order | `OrderEventsTest.paidOrderPublishesOneConfirmedEvent` | On a real Kafka |
| Redelivery is harmless | `ShipmentCreationTest.duplicateDeliveryCreatesOnce` | The same event twice creates one set of shipments |
| One courier per package | `CourierFlowTest.parallelClaimsHaveOneWinner` | 8 couriers claim one package at once: one wins |
| Out-of-order GPS | `PositionTest.resentAndOutOfOrderBatches` | Resent and out-of-order batches add no duplicates |
| The street stays private | `TrackingApiTest.publicViewHidesAddress` | The public view has city and state only |

The web app has Vitest unit tests and a Playwright suite against the running stack: a declined card
and then a good one on the same page (one order confirmed), Pix paid by the sandbox bank, and an edit
made in another tab (`412`). The courier app has Jest screen tests and tests of the position queue
offline, after a restart and with lost answers, plus a Playwright suite that drives its web build.

## What review caught

Each pull request got an independent AI review. Most findings were fixed on the branch before
merge, each with a test or check that failed first. The first three below were raised on the saga's
pull request as minor findings, deferred, and fixed in a follow-up pull request. These are the ones
that mattered:

- **One bad order stopped every reconciler pass, and two code paths locked stock in different
  orders.** The reconciler caught only Vintém errors, so a database error from one order's
  cancellation (a deadlock, for example) ended the pass before any capture or refund ran, every
  time. Fix: each expiry and each attempt runs in its own try/catch. Stock release now locks rows in
  product order, like checkout. That was not enough: checkout sorted with Java's `UUID.compareTo`,
  which compares signed longs and does not match the byte order Postgres uses. The two paths still
  disagreed, and only the new test showed it. Checkout now sorts the way Postgres does. Tests:
  `ReconcilerIsolationTest` (it makes one order's cancel throw with a Postgres trigger).
- **A resend could lose to the reconciler giving up.** The reconciler could mark an attempt as never
  sent just as the shopper resent the same key. Vintém then authorized a failed attempt, which was
  voided, and the key answered `422` from then on. Fix: a resend touches the attempt, and the
  reconciler fails it only if nothing changed since it read it. Test:
  `PaymentRecoveryTest.resendDuringAbandonWins`, with the fake Vintém holding the request mid-flight.
- **A new Pix charge for a cancelled order.** With Vintém down past the 15 minutes, the reconciler
  retried the lost Pix create and made a live charge for a dead order. Fix: for a cancelled order the
  charge is looked up, never created, and the order view shows a Pix code only while the order can be
  paid. Test: `PaymentRecoveryTest.pixForACancelledOrderIsNotCreatedAgain`.
- **Seller paths reachable without a key.** Seller authentication was a servlet filter on the raw
  URI, so `/%73eller/products` reached the controller unauthenticated; only a missing request
  attribute stopped it. Fix: Spring MVC interceptors, which use the same path matching as routing.
  Test: `SellerApiTest.encodedOrParameterizedSellerPathsStillNeedAKey`.
- **Kafka kept its log inside the container.** The broker image writes to `/tmp/kafka-logs` unless
  told otherwise. After the outbox marked an event as sent, `docker compose down` and `up` with
  shipping stopped lost that paid order's event for good. Fix: point the log directory at the
  mounted volume. Check: `scripts/check-kafka-durability.sh` writes a record, recreates the broker and
  expects the record back. It runs by hand, not in CI.
- **A tracking socket could miss the last status.** A buyer connecting while the delivery committed
  could read the old state and never get the final push or the close. Fix: register the connection
  before reading the snapshot. Test:
  `TrackingSessionsTest.connectionRacingTheLastStatusChangeIsStillClosed`.
- **Any courier could list every waiting package's tracking code.** Since the code follows the
  package live, that exposed every buyer's position once picked up. The available list now shows the
  seller and the destination district, with no street and no tracking code. Test: `CourierFlowTest.releaseReturnsToPool` asserts the list has no
  `street` and no `trackingCode`.

The first finding is the one I would bring up in an interview. Locking rows in a fixed order is the
textbook fix for deadlocks, and the code did sort. It sorted by a different order than the database.
The test that caught it holds a row lock from a second connection and checks which row each path
tries to take next, on real Postgres.

## Limits and next steps

- **No load test.** The concurrency tests prove correctness under contention, not throughput. The
  hot spot to measure first is the single stock row of a popular product, which every checkout for it
  updates.
- **One shipping instance.** WebSocket sessions live in memory. Several instances need a broadcast
  channel (Redis pub/sub, or a Kafka topic with one consumer group per instance)
  ([ADR 0009](adr/0009-shipments-and-live-tracking.md)).
- **One merchant, no split payments.** Paying each seller their share is out of scope
  ([ADR 0005](adr/0005-order-saga.md)).
- **Capabilities instead of accounts.** Whoever holds a cart, order or tracking id can use it.
  The operator is one shared token.
- **Lost card payments are found by description,** because Vintém has no lookup by idempotency key.
- **The resend fix relies on timing.** The 30 s grace has to be longer than the SDK's longest create
  call (about 11 s with retries). Nothing in the code ties the two together, so a larger SDK timeout
  could reopen the race.
- **A test gap on positions.** No test yet sends a newer point before an older one in a later
  batch, so "newest recorded, not last received" rests on the query, not on a test.
- **Sandbox GPS runs only while the app is open** on the shipment screen. A real courier app needs a
  background location task ([ADR 0010](adr/0010-courier-app.md)).

## How this was built

The code was written by AI (Claude Code) working from plans, under my direction and review. Each
feature has its plan in [`docs/plans/`](plans/), and its pull request lists the decisions and how to
review them. An independent AI review read each pull request. Findings it raised before merge were
fixed on the branch, or, when deferred as minor, in a follow-up pull request, as listed above.

---

Built with AI under the direction and review of Heitor Schleder.
