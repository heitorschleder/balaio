# X2b — Balaio demo GIFs and architecture diagrams Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Balaio's README opens with three recorded demos: a shopper buying, a seller listing a
product, and a courier delivering. Mermaid diagrams of the system, the payment saga and the
shipping flow replace the ASCII sketches. One command per app records each demo again.

**Architecture:** This is the X2a (Vintém, vintem#11) approach. Each demo is a Playwright spec under
`demo/` with its own `playwright.demo.config.ts`, so `npm run e2e` never runs it. It records the
real UI against the running compose stacks (Balaio plus Vintém for payment). It creates its own
sample data through the public APIs, then turns the `.webm` into a GIF with `scripts/demo-gif.sh`
(ffmpeg, two-pass palette), copied from vintem. GIFs live in `docs/images/`.

**Tech Stack:** Playwright 1.65 (already in `apps/web` and `apps/courier`), ffmpeg, Mermaid.

**Spec:** `docs/superpowers/specs/2026-11-29-portfolio-roadmap-design.md` (§2 "README em inglês com
vídeo/GIF de demo", "arquitetura documentada (ADRs, diagramas)"; §3 "a demo é vídeo/GIF gravado +
instruções no README").

## Global Constraints

- Everything runs locally against `docker compose up` (Balaio) and Vintém's compose stack. No hosted services.
- Public text is in English. Sample sellers and couriers are labeled "(sample)" (DESIGN-RULES "Seed data").
- Demos never fake UI: every frame is the real app against the real services.
- The web app has no buyer tracking page (tracking is the API, the WebSocket and the courier app), so the "tracking" demo is the courier app. Do not add a tracking page in this item.
- No new runtime dependencies; dev-time only. ffmpeg is a documented prerequisite for recording.
- Commits end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.

## Review Focus

- Re-running on a used database: every demo creates a fresh seller (and courier) per run, so stock, product lists and claims never depend on earlier runs. Each spec must pass twice in a row.
- Vintém antifraud `card_velocity` counts a card across runs. The storefront demo pays with a new Luhn-valid card each run, so payment is never risk-declined on the third run.
- The demo specs must not run in `npm run e2e` / `npm test` (different `testDir`; Jest `testPathIgnorePatterns` in courier). Lint and typecheck must cover them.
- `demo-gif.sh` with ffmpeg missing or input missing → non-zero exit with a clear message (tested).
- GIF weight: each GIF ≤ 4 MB.

---

### Task 1: `scripts/demo-gif.sh` (webm → GIF)

**Files:**
- Create: `scripts/demo-gif.sh`, `scripts/demo-gif.test.sh` (copied from vintem `x2a-demo-gifs-diagrams`, same interface)

**Interfaces:**
- Produces: `scripts/demo-gif.sh <input> <output.gif> [width=960] [fps=10]`; exit 2 on usage or missing input, 3 when ffmpeg is missing.

- [ ] **Step 1:** Add `scripts/demo-gif.test.sh` first. Run `bash scripts/demo-gif.test.sh` → FAIL (script missing).
- [ ] **Step 2:** Add `scripts/demo-gif.sh`. Run the test → `all passed`.
- [ ] **Step 3: Commit** `feat(demo): script to turn recorded videos into GIFs`.

### Task 2: Storefront and seller demos (`apps/web`)

**Files:**
- Create: `apps/web/playwright.demo.config.ts`, `apps/web/demo/record.ts`, `apps/web/demo/storefront.demo.ts`, `apps/web/demo/seller.demo.ts`
- Modify: `apps/web/package.json` (`"demo": "playwright test -c playwright.demo.config.ts"`)
- Output: `docs/images/demo-storefront.gif`, `docs/images/demo-seller.gif`

**Interfaces:**
- Consumes: `createSeller`, `createProduct`, `fillAddress`, `signInAsSeller`, `vintemIsUp` from `e2e/sandbox.ts`. `createSeller` gains an optional `name` parameter: `createSeller(request, name?: string)`, defaulting to the current `E2E Loja …` name.
- Produces: `saveGif(page, name, width): Promise<string>` and `hold(page, ms = 1500)` in `demo/record.ts` (same as vintem's).

- [ ] **Step 1:** Config: `testDir: "demo"`, `testMatch: "*.demo.ts"`, 1 worker, viewport and video 1280x720, `video: { mode: "on", size }`, `slowMo: 250`, timeout 180 s, baseURL `WEB_URL ?? http://localhost:8423`.
- [ ] **Step 2:** `storefront.demo.ts`, `records a shopper buying by card`:
  - Skip with a reason when Vintém is down.
  - Seed a fresh seller `Torrefação Serra Alta (sample)` with 3 active products: `Café especial Serra Alta 250 g` R$ 42,90 (cafe), `Café especial Serra Alta 1 kg` R$ 149,00 (cafe), `Coador de pano Serra Alta` R$ 18,50 (cozinha). Each has stock 10.
  - On screen: search `serra alta` → `3 products` → click the Café filter → `2 products` → open the 250 g product → quantity 2 → `Add to cart` → cart → fill buyer `Ana Lima`, `ana@example.com` and the address with `pressSequentially` → `Place order` → `Awaiting payment`. Then pay with a new Luhn-valid card (`freshApprovedCard()`, local to the spec, as in vintem's dashboard demo) → `Confirmed` and `Paid by card.`.
  - Save `demo-storefront` at width 960.
- [ ] **Step 3:** `seller.demo.ts`, `records a seller listing a product`:
  - Seed a fresh seller `Ateliê Barro Vivo (sample)` with 2 active products: `Caneca de cerâmica 300 ml` R$ 59,00 and `Prato raso de cerâmica 27 cm` R$ 84,00 (cozinha).
  - On screen: sign in with the key → the product list → `New product` → SKU `ABV-003`, `Travessa de cerâmica oval`, cozinha, `129,00` → `Create product` → draft notice → status Active → `Save changes` → `Saved.` → `Products` → the row shows `R$ 129,00` and `Active` → `View in the store` from the product page shows the public page.
  - Save `demo-seller` at width 960.
- [ ] **Step 4:** Run `npm run demo` against the running stacks twice → PASS both times, GIFs ≤ 4 MB. Extract frames (`ffmpeg -i x.gif -vf "select=not(mod(n\,40))" -vsync 0 /tmp/f%02d.png`) and look at them.
- [ ] **Step 5:** `npm run lint && npm run typecheck && npm test` → green. `npx playwright test --list` does not list the demos.
- [ ] **Step 6: Commit** `feat(web): recorded demos of the storefront and the seller dashboard`.

### Task 3: Courier demo (`apps/courier`)

**Files:**
- Create: `apps/courier/playwright.demo.config.ts`, `apps/courier/demo/record.ts` (same helper), `apps/courier/demo/courier.demo.ts`, `apps/courier/demo/order.ts`
- Modify: `apps/courier/package.json` (`demo` script), `apps/courier/jest.config.js` (ignore `demo/`), `apps/courier/README.md` (Demo section)
- Output: `docs/images/demo-courier.gif`

**Interfaces:**
- Consumes: `createCourier`, `waitForShipment`, `tracking`, `SHIPPING_URL` from `e2e/seed.ts`.
- Produces: `placePaidPixOrder(sellerName: string): Promise<string>` (order id) in `demo/order.ts`. It does a real order through the services: create a seller (catalog admin), an active product, stock, a cart, checkout with a Curitiba address, `POST /orders/{id}/payments {"method":"PIX"}`, then the payer's bank on Vintém (`/sandbox/pix/{txid}/pay`, with the txid found by the order id in the description), and it polls until `CONFIRMED` (60 s). No Kafka shortcut: the shipment comes from the real `order.confirmed`.

- [ ] **Step 1:** Config: the webServer from `playwright.config.ts` (serve `dist` on 8424), `testDir: "demo"`, viewport and video 390x844, slowMo 250, timeout 180 s.
- [ ] **Step 2:** `courier.demo.ts`, `records a courier delivering a package`:
  - Skip when Vintém is down.
  - Seller `Empório Vila Rica (sample)` (fresh seller per run), courier `Rita Moreira (sample)` (fresh per run).
  - On screen: sign in → the empty My deliveries → Available → claim the package from `Empório Vila Rica (sample)` → tracking code and address visible → `Confirm pickup` → `Sandbox GPS · simulated route` → wait for `Last point sent hh:mm:ss`. The API `tracking(code)` reports `PICKED_UP` with a position. Then `Mark delivered` → `Delivered at hh:mm.`.
  - Earlier runs leave other packages from the same seller name in Available only if a run failed. Available is oldest first, so claim the last matching button, then assert the screen shows this order's code.
  - Save `demo-courier` at width 390.
- [ ] **Step 3:** `npm run export:web && npm run demo` twice → PASS; GIF ≤ 4 MB; inspect the frames.
- [ ] **Step 4:** `npm run lint && npm run typecheck && npm test -- --ci` green; `npx playwright test --list` and `npx jest --listTests` exclude `demo/`.
- [ ] **Step 5: Commit** `feat(courier): recorded demo of the courier app`.

### Task 4: README — demos and Mermaid diagrams

**Files:**
- Modify: `README.md`

- [ ] **Step 1:** Add a "Demo" section under the intro: the storefront and seller GIFs, plus the courier GIF at `width="390"`, with alt text, and one paragraph on how to record them again.
- [ ] **Step 2:** Replace the four ASCII sketches with Mermaid, checked against the code and the ADRs (0003, 0005, 0008, 0009):
  - A `flowchart LR` of the whole system: shopper/seller → web (Next.js BFF) → catalog, orders. Catalog → its DB → search_outbox → indexer → OpenSearch. Orders → its DB → Vintém (card/Pix) with webhooks back. Orders' outbox → Kafka `balaio.orders.v1` → shipping inbox → its DB. Courier app → shipping. Buyer → `GET /tracking` and WebSocket.
  - A `sequenceDiagram` of "Pay by card": idempotency key from the attempt, authorize, capture, CONFIRMED and the outbox row in one transaction; the reconciler for lost responses and expiry.
  - A `sequenceDiagram` of "order.confirmed → delivered": relay → Kafka → inbox (drops redeliveries) → one shipment per seller → courier claim (one winner) → pickup → positions → WebSocket push after commit → deliver closes the socket.
- [ ] **Step 3:** Render each block with `npx -y -p @mermaid-js/mermaid-cli mmdc -i x.mmd -o /tmp/x.svg` → no parse errors. Look at the output.
- [ ] **Step 4: Commit** `docs: demo GIFs and Mermaid diagrams in the README`.

### Task 5: Verify and open the PR

- [ ] Full suite: `./gradlew build`, web `lint/typecheck/test/build`, courier `lint/typecheck/test/export:web`, `bash scripts/demo-gif.test.sh`.
- [ ] §10 self-review. Inspect GIF frames for leftover test data, wrong labels, unreadable text.
- [ ] Copy this plan to `docs/plans/`, push, and open the PR `[X2b] ...`.
