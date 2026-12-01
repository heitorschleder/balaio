# M6 — Buyer tracking page (balaio) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The storefront order page shows the delivery address and, once the order is confirmed, a live, map-free tracking timeline per seller package, fed by the shipping WebSocket with reconnect and a polling fallback.

**Architecture:** The order page (server component) reads the order from orders and the shipments from shipping (`GET /orders/{id}/shipments`, then `GET /tracking/{code}` each) and renders them. A client component per shipment opens `ws://<public shipping>/ws/tracking/{code}` from the browser (ADR 0009 designed the socket as public; a tracking code is the capability), merges `snapshot`/`status`/`position` messages by `updatedAt`/`recordedAt`, reconnects with backoff and, after repeated failures, polls a Next route handler (`/api/tracking/{code}`) that reads shipping server-side. This is a deliberate, documented exception to ADR 0006 (browser talks only to the web app), recorded in ADR 0011. All state logic lives in a framework-free `lib/tracking.ts`, unit-tested with vitest.

**Tech Stack:** Next.js 16, React 19, TypeScript strict, vitest (node env), Playwright e2e against the compose stack + Vintém sandbox.

**Spec:** `docs/superpowers/plans/2026-11-29-roadmap-backlog.md` item M6; `balaio/docs/adr/0009-shipments-and-live-tracking.md` (socket protocol).

## Global Constraints

- Public text in English; no reference-company brands; `docs/DESIGN-RULES.md` binding (tokens only, status colour always with text, no map, no decoration).
- The public tracking view never shows street/number/recipient; the order page may show the full address (the order id is already the buyer's capability and shows name and email).
- Browser-visible shipping URL is read at request time from `SHIPPING_PUBLIC_URL` (default `http://localhost:8422`), never baked in at build time. Server side uses `SHIPPING_URL` (default `http://localhost:8422`; compose `http://shipping:8080`).
- Every commit ends with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.

## Review Focus

1. Shipping down when the order page renders → order page still renders (payment, lines, address) with a "Tracking is unavailable right now" notice, not the error page. (Task 2 unit test on `loadTracking`.)
2. Order just confirmed, shipments not created yet (Kafka in flight) → "Preparing your shipment" and the page refreshes until they appear. (Task 3 e2e asserts the timeline appears without a manual reload.)
3. Out-of-order messages (a `status` pushed before the `snapshot`, an older position after a newer one) → keep the newest. (Task 1 unit tests.)
4. Socket closed with 4404 or 1000 after a finished shipment → no reconnect loop. (Task 1 `nextStep` tests.)
5. Socket never opens (blocked port, proxy) → after 3 failed attempts the client polls every 10 s and says so. (Task 1 tests + manual check with a wrong `SHIPPING_PUBLIC_URL`.)

---

### Task 1: Tracking state logic (`lib/tracking.ts`)

**Files:** Create `apps/web/lib/tracking.ts`, `apps/web/lib/tracking.test.ts`; Modify `apps/web/lib/types.ts`.

**Interfaces — Produces:**
- types `ShipmentStatus = "READY_FOR_PICKUP"|"ASSIGNED"|"PICKED_UP"|"DELIVERED"|"DELIVERY_FAILED"`, `TrackingPosition {lat; lng; accuracyM?; recordedAt}`, `TrackingView {trackingCode; status; sellerName; destination{city,state}; items{title,quantity}[]; timeline{status,note?,at}[]; currentPosition?; updatedAt}`, `OrderShipment {trackingCode; sellerName; status}` in `types.ts`; `OrderView.shippingAddress?: ShippingAddress & { recipient?: string }`.
- `isFinished(status): boolean`
- `applyMessage(current: TrackingView, raw: string): TrackingView` — parses one socket message; `snapshot`/`status` replace only when `updatedAt >= current.updatedAt`; `position` sets `currentPosition` only when status is `PICKED_UP` and `recordedAt` is newer; unparseable/unknown messages return `current`.
- `nextStep(close: {code: number; failures: number; finished: boolean}): {kind: "stop"} | {kind: "retry"; delayMs: number; poll: boolean}` — stop on 4404 or when finished; otherwise delay `min(1000 * 2^(failures-1), 30000)`, `poll` when `failures >= 3`.
- `POLL_INTERVAL_MS = 10_000`, `trackingSocketUrl(publicBase: string, code: string): string` (http→ws, https→wss).
- `isTrackingCode(code): boolean` — `/^BL[2-9A-HJ-NP-Z]{10}$/`.

- [ ] Step 1: tests: newer snapshot replaces; older status ignored; position newer while PICKED_UP sets it; older position ignored; position while DELIVERED ignored; garbage returns same object; `nextStep` 4404→stop, finished→stop, failures 1/2/3/10 → 1000/2000/4000(poll)/30000(poll); socket url http/https; tracking code valid/invalid (`BL0…`, lowercase).
- [ ] Step 2: run `npx vitest run lib/tracking.test.ts` → fails (module missing).
- [ ] Step 3: implement.
- [ ] Step 4: tests pass; commit.

### Task 2: Server reads + order page + route handler + ADR

**Files:** Modify `lib/http.ts` (add `"shipping"` service, `SHIPPING_URL`); Create `lib/shipping.ts` (+ test), `app/api/tracking/[code]/route.ts`, `app/(shop)/orders/[id]/LiveTracking.tsx`, `app/(shop)/orders/[id]/tracking.module.css`, `docs/adr/0011-buyer-tracking-page.md`; Modify `app/(shop)/orders/[id]/page.tsx`, `compose.yaml` (web: `SHIPPING_URL`, `SHIPPING_PUBLIC_URL`, depends_on shipping healthy), README (ADR list, tracking section, env vars).

**Interfaces — Produces:** `loadTracking(orderId: string, opts?: {baseUrl?: string}): Promise<{ok: true; shipments: TrackingView[]} | {ok: false}>` in `lib/shipping.ts` (any ApiError → `{ok:false}`); `<LiveTracking initial={TrackingView} publicUrl={string} />`.

- [ ] Step 1: `lib/shipping.test.ts` against a local `node:http` server (as `http.test.ts` does): two shipments → two views in order; server closed → `{ok:false}`; empty list → `{ok:true, shipments: []}`.
- [ ] Step 2: run, fails; implement; passes.
- [ ] Step 3: route handler: invalid code → 404 JSON; ApiError 404 → 404; other → 503; ok → JSON with `Cache-Control: no-store`.
- [ ] Step 4: page: "Delivery address" block (recipient, street + number, complement, district, city–state, CEP formatted `80010-000`) in the side panel column; when CONFIRMED, a "Delivery" section: unavailable notice / preparing + `AutoRefresh` / one `LiveTracking` per shipment. Each `LiveTracking`: heading "Package from <seller>", status badge, tracking code with copy, connection line (`Live` / `Reconnecting…` / `Live updates unavailable; checking every 10 seconds` / nothing when finished) in `role="status"`, latest position while PICKED_UP ("Last GPS point -25.42840, -49.27330, ±12 m, recorded 14:03:10" + Sandbox tag), timeline as an ordered list newest first with human labels.
- [ ] Step 5: ADR 0011; compose; README. `npm run lint && npm run typecheck && npm test && npm run build`. Commit.

### Task 3: e2e + demo GIF

**Files:** Modify `e2e/sandbox.ts` (courier helpers: `createCourier`, `courierShipmentFor(sellerName)`, `courierStep`, `sendPosition`), Create `e2e/tracking.spec.ts`; Modify `demo/storefront.demo.ts`; regenerate `docs/images/demo-storefront.gif`.

- [ ] Step 1: e2e (skips without Vintém): place order, pay by card, see "Delivery address" with the street, then "Ready for pickup" without reload; via API claim → page shows "Courier assigned"; pickup + position → page shows the GPS point; deliver → "Delivered", GPS point gone, connection line gone. All without `page.reload()`.
- [ ] Step 2: e2e: order page for a confirmed order while `SHIPPING_PUBLIC_URL` is unreachable is covered by unit tests only (can't change env in the running stack) — documented.
- [ ] Step 3: rebuild web (`docker compose up -d --build web`), run e2e suite, run `npm run demo -- storefront`, check GIF < 4 MB; screenshots 390/1440 of the order page; commit.
