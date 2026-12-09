# 0019 - Buyer accounts, in the orders service, with a support pass for Prosa

- Status: proposed
- Date: 2026-12-08

## Context and problem

Until now a buyer had no account. A cart id in a cookie and an order id in a link were the only
access, so a buyer could not see past orders, typed their name and address on every checkout, and
Prosa's chat widget had to ask for the order number and the checkout email before it could say where
a package was. Guest checkout has to keep working: the journey (`vitrine/demo journey`), the e2e tests
and anyone who does not want an account depend on it.

## Considered options

- **Accounts in a new service.** Clean separation, but one more container in a stack that already
  had to be trimmed to fit 8 GB (E7), and checkout would call it on every order.
- **Accounts in the web app (its own database or cookies only).** The web app has no database, and
  "My orders" needs a query over orders anyway.
- **Accounts in the orders service**, which already owns carts, orders and buyers' details.

For telling Prosa who the buyer is:

- **A shared HMAC secret.** Balaio signs the buyer id and Prosa verifies it. Prosa then still needs an
  endpoint on Balaio to list that buyer's orders, and both stacks need the same secret configured.
- **A support pass.** Each session gets a second random token that can do one thing: read that buyer's
  newest orders. Balaio stays the authority, and no secret is shared.

## Decision

Accounts live in the orders service, and each session carries a support pass.

- `buyer_account` holds the email (trimmed, lower-cased, unique), the name and a BCrypt hash
  (`spring-security-crypto`, the same as Vintém's wallet). There is no e-mail verification in the
  sandbox, and the sign-up page says so.
- **Sessions.** Signing up or in creates a `buyer_session` with two tokens, `bs_…` (the session) and
  `sp_…` (the support pass). Each is 32 random bytes, stored as sha256. A session lasts 7 days
  (`ORDERS_BUYER_SESSION_TTL`). Signing out deletes the row, so both tokens stop working at once.
- **Throttle.** Five failed sign-ins in a row lock the email for 15 minutes, counted per email typed
  whether or not an account has it. An unknown email and a wrong password get the same `401`, the same
  lockout and the same BCrypt cost, so sign-in does not tell which emails have accounts. Sign-up does
  (`409 email-taken`): the alternative is a confirmation e-mail, and the sandbox sends none.
- **Orders belong to the account they were placed from.** Checkout with `Authorization: Bearer bs_…`
  stores `buyer_id` on the order, and the order takes the account's email, whatever the form said. A
  session that ended is a `401`, never a guest order behind the buyer's back. The web app then signs
  the buyer out and says the order was not placed. Without the header, checkout works as before.
- **Guest orders are not claimed** by signing up with the same email. Nobody proved they own that
  address, so a stranger could otherwise collect someone's order history.
- **"My orders"** (`GET /buyers/me/orders`) lists the account's orders, newest first. The checkout
  defaults (`GET /buyers/me`) are the CPF and address of the newest order. Nothing is copied onto the
  account, so there is no second address to keep in sync.
- **Support pass.** `GET /support/orders` with `Bearer sp_…` returns the buyer's name and their 5
  newest orders, in the same view as `GET /orders/{id}`. The web app writes the pass into shop pages as
  `<meta name="prosa-buyer-pass">`, only when `PROSA_WIDGET_URL` is set and a buyer is signed in.
  Prosa's loader reads it and hands it to the widget's frame (Prosa ADR 0013).
- **In the web app** both tokens are httpOnly cookies on `/` (`balaio_buyer`, `balaio_support_pass`).
  The session token never reaches the browser's scripts. The pass does, through the meta tag, and that
  is the trade-off below.

## Consequences

- Any script on a shop page can read the support pass, including Prosa's loader (ADR 0014 already
  treats that script as the shop's own). The pass reads only that buyer's 5 newest orders, which their
  order links already show. It cannot change anything, and it ends at sign-out.
- The per-email lockout does not stop one password being tried across many emails. In front of the
  public internet, `POST /buyers/sessions` needs a per-IP limit at the edge (Comporta fits). The web
  app calls the service from the server, so the service cannot see the buyer's IP.
- Old sessions are only deleted at sign-out. Expired rows stay until a retention job exists, which this
  sandbox does not need yet.
- A buyer who changes nothing gets the last order's address. Several saved addresses would need an
  address book, which is left out.
- The migration is V7. V6 belongs to E4 (seller stock), which should merge first. A database that ran
  V7 without V6 would refuse to start once V6 arrives (Flyway's validation), so the order matters for
  local databases. CI uses fresh databases.
