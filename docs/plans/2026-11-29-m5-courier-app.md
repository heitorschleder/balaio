# M5 Courier App Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A React Native + Expo app (`apps/courier` in balaio) that lets a courier sign in with a `ck_test_` key, claim waiting packages, pick them up, send sandbox GPS points while on the way, and deliver or report a failed delivery, against the M3 shipping service.

**Architecture:** One Expo app, TypeScript strict, React Navigation (bottom tabs "Deliveries" / "Available" + a stack for the shipment detail). A typed API client wraps `/courier/shipments/**` and maps RFC 7807 problems to typed errors. GPS is a sandbox feature: a deterministic route simulator produces points every 5 s while a picked-up shipment is open; points go into a persisted queue (AsyncStorage) and are flushed in batches of at most 100; the server dedups by `recordedAt`, so resending after a lost response is safe. The shipping service gains a CORS allowlist for the web build (used for Playwright screenshots and e2e).

**Tech Stack:** Expo SDK 58 (latest), React Native, TypeScript strict, `@react-navigation/native` + `native-stack` + `bottom-tabs`, `expo-secure-store`, `@react-native-async-storage/async-storage`, Jest (`jest-expo`) + `@testing-library/react-native`, Playwright against `expo export -p web`. Backend: Spring Boot (shipping service, existing).

**Spec:** `docs/superpowers/specs/2026-11-29-portfolio-roadmap-design.md` (Market: "app do entregador (React Native)"), backlog item M5, ADR 0008 in balaio (shipping API contract).

## Global Constraints

- Branch `m5-courier-app` from `m3-inventory-shipments-tracking` (M3 is PR balaio#3, not merged yet); the PR body says so.
- Public text in English; README says "Built with AI under the direction and review of Heitor Schleder" (already there).
- `docs/DESIGN-RULES.md` binding: reuse Balaio tokens (warm greys, ochre accent `#8a4a10`, 4 px radius, 4 px spacing scale, status colours always with a text label); no gradients, no emoji, no decorative icons.
- GPS is labelled "Sandbox GPS" in the UI; never presented as the device's real location.
- Every commit ends with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- Node 20.9+; npm with a committed `package-lock.json`.

## Review Focus

1. Response lost after claim/pickup/deliver (network drop) → retrying the same action shows the current state, never an error screen (server repeats are idempotent; client must retry the same call, not guess). Test in Task 3.
2. Another courier wins the claim → `409 shipment-taken` shows "Another courier claimed this package" and removes the row. Test in Task 4.
3. Offline while on the way → points stay queued across app restarts, are sent oldest-first in batches ≤100 when back, points older than 24 h are dropped before sending (the server refuses the whole batch otherwise). Test in Task 2.
4. Shipment finished elsewhere (delivered, or released) while points are queued → `409`/`404` on positions clears that shipment's queue instead of retrying forever. Test in Task 2.
5. Wrong or revoked key → 401 on any call returns to sign-in with "This courier key was not recognised", and the stored key is deleted. Test in Task 3.

---

### Task 1: Shipping CORS allowlist for the courier web build

**Files:**
- Create: `services/shipping/src/main/java/dev/balaio/shipping/courier/CorsConfig.java`
- Modify: `services/shipping/src/main/resources/application.yml`, `compose.yaml` (shipping env)
- Test: `services/shipping/src/test/java/dev/balaio/shipping/courier/CourierCorsTest.java`

**Interfaces:**
- Produces: property `shipping.courier.cors-allowed-origin-patterns` (list, default empty = no CORS); env `SHIPPING_COURIER_CORS_ALLOWED_ORIGIN_PATTERNS`; compose default `${COURIER_CORS_ORIGINS:-http://localhost:*,http://127.0.0.1:*}`.

- [ ] **Step 1: Write failing tests** (extend `IntegrationTestBase`, set the property to `http://localhost:*` via `@TestPropertySource`):
  - `preflightFromAllowedOriginIsAccepted`: `OPTIONS /courier/shipments` with `Origin: http://localhost:8424`, `Access-Control-Request-Method: POST`, `Access-Control-Request-Headers: authorization,content-type` → 200, `Access-Control-Allow-Origin: http://localhost:8424`, allow-headers contains `authorization`.
  - `preflightFromOtherOriginIsRefused`: `Origin: https://evil.example` → 403, no allow-origin header.
  - `preflightDoesNotNeedAKey`: the allowed preflight has no `Authorization` and still is 200 (the auth interceptor must not run on preflight).
- [ ] **Step 2: Run** `./gradlew :services:shipping:test --tests '*CourierCorsTest'` → FAIL.
- [ ] **Step 3: Implement** `CorsConfig implements WebMvcConfigurer.addCorsMappings` for `/courier/**`, methods GET/POST, headers `Authorization, Content-Type`, max age 600, only when the list is non-empty. If the courier interceptor rejects preflights, skip it in `CourierAuthInterceptor.preHandle` when `CorsUtils.isPreFlightRequest(request)`.
- [ ] **Step 4: Run** the test → PASS; `./gradlew :services:shipping:test` → PASS.
- [ ] **Step 5: Commit** `feat(shipping): CORS allowlist for the courier app's web build`.

### Task 2: App scaffold, tokens, API client and the GPS queue (pure logic)

**Files:**
- Create: `apps/courier/` via `npx create-expo-app@latest courier --template blank-typescript`, then: `package.json` scripts (`start`, `web`, `lint`, `typecheck`, `test`, `export:web`, `e2e`), `jest.config.js` (preset `jest-expo`), `eslint.config.js` (`eslint-config-expo`), `tsconfig.json` (`strict: true`), `app.json` (name "Balaio Courier", slug `balaio-courier`, web output `single`).
- Create: `apps/courier/src/theme.ts` (tokens copied from the Balaio web tokens: colors, `space(n)=4n`, `radius=4`, text sizes 12/13/14/16/20).
- Create: `apps/courier/src/api/types.ts`, `apps/courier/src/api/client.ts`, `apps/courier/src/api/client.test.ts`.
- Create: `apps/courier/src/gps/route.ts`, `route.test.ts`, `apps/courier/src/gps/queue.ts`, `queue.test.ts`.

**Interfaces:**
- Produces (`types.ts`): `ShipmentStatus = 'READY_FOR_PICKUP'|'ASSIGNED'|'PICKED_UP'|'DELIVERED'|'DELIVERY_FAILED'`; `FailureReason = 'RECIPIENT_ABSENT'|'ADDRESS_NOT_FOUND'|'REFUSED'|'DAMAGED'`; `AvailableShipment`, `CourierShipment`, `Address`, `Item`, `PositionPoint {lat,lng,recordedAt:string,accuracyM?:number}` mirroring `CourierController` records.
- Produces (`client.ts`): `class ApiError extends Error { status: number; slug: string | null }` (slug = last path segment of problem `type`), `class NetworkError extends Error`; `createClient({ baseUrl, key, fetch? })` returning `{ mine(), available(limit?), get(id), claim(id), release(id), pickUp(id), deliver(id), fail(id, reason), sendPositions(id, points): Promise<{accepted:number;duplicates:number}> }`. A fetch rejection → `NetworkError`; non-2xx → `ApiError` with the problem `detail` as message.
- Produces (`route.ts`): `sandboxRoute(shipmentId: string, state: string): (tick: number) => {lat:number;lng:number}`: starts at the capital of the UF (`CAPITALS: Record<string,[number,number]>`, all 27; unknown UF → São Paulo), walks toward a destination 1–3 km away whose bearing and distance come from a hash of `shipmentId`, ~40 m per tick, stops at the destination.
- Produces (`queue.ts`): `createPositionQueue({ storage, send, now })` with `enqueue(shipmentId, point)`, `pending(shipmentId): Promise<number>`, `flush(shipmentId): Promise<FlushResult>`, `clear(shipmentId)`; `FlushResult = 'sent'|'empty'|'offline'|'closed'`. Storage key `courier.positions.<shipmentId>`, `storage` has the AsyncStorage `getItem/setItem/removeItem` shape.

- [ ] **Step 1: Scaffold**, install deps (`npx expo install @react-navigation/native @react-navigation/native-stack @react-navigation/bottom-tabs react-native-screens react-native-safe-area-context expo-secure-store @react-native-async-storage/async-storage react-dom react-native-web @expo/metro-runtime`, dev: `jest jest-expo @testing-library/react-native @types/jest eslint eslint-config-expo @playwright/test`). `npm run typecheck` and `npx jest --passWithNoTests` pass. Commit `build(courier): Expo app scaffold`.
- [ ] **Step 2: Failing tests** — `client.test.ts` with a fake fetch:
  - `sends the key as a bearer token` (header `Authorization: Bearer ck_test_x`).
  - `maps a problem response to ApiError` (409 `type: https://balaio.dev/problems/shipment-taken`, detail "x" → `status 409`, `slug 'shipment-taken'`, message "x").
  - `maps a rejected fetch to NetworkError`.
  - `fail posts the reason` (body `{"reason":"REFUSED"}`).
  `route.test.ts`: `starts at the state capital` (`sandboxRoute(id,'PR')(0)` ≈ Curitiba −25.4284, −49.2733 within 1e-6), `same shipment gives the same route`, `moves at most 50 m per tick`, `unknown state starts in São Paulo`.
  `queue.test.ts` (in-memory storage, fake `send`, injectable `now`):
  - `sends queued points oldest first in batches of at most 100` (250 points → 3 calls of 100/100/50, order by `recordedAt`).
  - `keeps points when offline and sends them after a restart` (send throws `NetworkError` → `'offline'`, pending 3; new queue on same storage → flush sends 3).
  - `drops points older than 24 hours before sending`.
  - `clears the queue when the shipment is closed` (send throws `ApiError` 409 or 404 → `'closed'`, pending 0).
  - `a lost response is resent unchanged` (send resolves only on second call; the same points are sent twice; server dedup makes it safe).
- [ ] **Step 3: Run** `npx jest src/api src/gps` → FAIL.
- [ ] **Step 4: Implement** the three modules. A batch is removed from storage only after `send` resolves.
- [ ] **Step 5: Run** → PASS; `npm run typecheck && npm run lint` → clean.
- [ ] **Step 6: Commit** `feat(courier): API client, sandbox route and offline position queue`.

### Task 3: Session (sign in / sign out) and app shell

**Files:**
- Create: `apps/courier/src/session/keyStore.ts` (`expo-secure-store` on native; memory on web, `Platform.OS === 'web'`), `apps/courier/src/session/SessionContext.tsx`, `apps/courier/src/screens/SignInScreen.tsx`, `SignInScreen.test.tsx`, `apps/courier/src/config.ts` (`SHIPPING_URL = process.env.EXPO_PUBLIC_SHIPPING_URL ?? 'http://localhost:8422'`), `apps/courier/src/ui/` (`Button.tsx`, `StatusLabel.tsx`, `Notice.tsx` — only what the screens use), `App.tsx` (navigation).

**Interfaces:**
- Produces: `useSession(): { client: Client | null; courierKey: string | null; signIn(key: string): Promise<void>; signOut(): Promise<void>; handleError(e: unknown): string }`. `signIn` validates with `client.mine()`; a 401 throws `ApiError`. `handleError` returns a user message and, on 401, signs out (Review Focus 5). Messages: 401 → "This courier key was not recognised."; `NetworkError` → "Can't reach the shipping service. Check your connection and try again."
- `StatusLabel` maps statuses to text: Waiting for courier / Assigned to you / On the way / Delivered / Delivery failed, using status token pairs.

- [ ] **Step 1: Failing tests** (`SignInScreen.test.tsx`, fake client factory injected via context):
  - `rejects a key that does not look like a courier key` ("Courier keys start with ck_test_", no request sent).
  - `shows the not-recognised message on 401`.
  - `signs in and stores the key` (key store `save` called; `onSignedIn` navigates).
  - `retries keep the button disabled while the request runs` (double press → one request).
  - `SessionContext`: `a 401 from any call signs out and deletes the key`.
- [ ] **Step 2: Run** → FAIL. **Step 3: Implement.** Sign-in screen: one field (`ck_test_…`, secureTextEntry off, autocapitalize none), a "Sign in" button, the service URL shown small and muted, a "Sandbox" label, and the sample key hint text "Sandbox sample courier: ck_test_SampleCourierJoaoSandbox00000001".
- [ ] **Step 4: Run** → PASS. **Step 5: Commit** `feat(courier): sign in with a courier key`.

### Task 4: Deliveries and Available lists

**Files:**
- Create: `apps/courier/src/screens/DeliveriesScreen.tsx`, `AvailableScreen.tsx`, tests next to each; `apps/courier/src/ui/ShipmentRow.tsx`.

- [ ] **Step 1: Failing tests:**
  - Deliveries: `lists my shipments with status labels` (seller, district/city, "On the way"); `empty state explains how to get work` ("No deliveries assigned to you. Claim a package in Available."); `error state offers retry` (NetworkError → message + "Try again" reloads); signs out on 401.
  - Available: `lists waiting packages` (seller, district, city/UF, "3 items", waiting since hh:mm); `claim opens the shipment` (calls `claim(id)`, navigates to `Shipment` with id); `taken by another courier` (409 `shipment-taken` → "Another courier claimed this package." and the row is removed); `claim retried after a lost response` (first call NetworkError, press again → second `claim` resolves → navigates); empty state "No packages are waiting for a courier right now."
- [ ] **Step 2: Run** → FAIL. **Step 3: Implement** with `FlatList`, pull-to-refresh, reload on focus (`useFocusEffect`). Rows are list rows with a bottom border, not cards.
- [ ] **Step 4: Run** → PASS. **Step 5: Commit** `feat(courier): deliveries and available packages`.

### Task 5: Shipment detail, actions and sandbox GPS

**Files:**
- Create: `apps/courier/src/screens/ShipmentScreen.tsx`, `ShipmentScreen.test.tsx`, `apps/courier/src/gps/useSandboxGps.ts`, `useSandboxGps.test.tsx`.

**Interfaces:**
- Consumes: `createPositionQueue`, `sandboxRoute`, `useSession`.
- Produces: `useSandboxGps(shipment: CourierShipment | null, { intervalMs = 5000 }) → { pending: number; lastSentAt: Date | null; state: 'idle'|'sending'|'offline' }` — active only when `status === 'PICKED_UP'`; each tick enqueues one point (`accuracyM: 8`) and flushes.

- [ ] **Step 1: Failing tests:**
  - Detail shows tracking code, recipient, full address, items with quantities.
  - ASSIGNED → "Confirm pickup" calls `pickUp`; "Give back" calls `release` and goes back.
  - PICKED_UP → "Mark delivered" flushes the queue first, then `deliver`; result screen text "Delivered" and the shipment no longer offers actions.
  - "Report failed delivery" shows the four reasons as labelled options (Recipient absent / Address not found / Refused by recipient / Package damaged); choosing one calls `fail(id, 'RECIPIENT_ABSENT')`.
  - Lost response on deliver: first `deliver` NetworkError shows the connection message; pressing again calls `deliver` again and shows Delivered (Review Focus 1).
  - `useSandboxGps` (fake timers): `enqueues and sends a point every interval while on the way`; `does nothing before pickup`; `shows pending points while offline`.
  - Detail panel text while picked up: "Sandbox GPS · simulated route" + "Last point sent 14:02:05" or "3 points waiting for connection".
- [ ] **Step 2: Run** → FAIL. **Step 3: Implement.** Buttons disabled while a request runs. **Step 4: Run** → PASS; `npm run lint && npm run typecheck && npm test`.
- [ ] **Step 5: Commit** `feat(courier): shipment actions and sandbox GPS`.

### Task 6: Web e2e, screenshots, CI, docs

**Files:**
- Create: `apps/courier/playwright.config.ts` (serves `dist/` with `npx serve -s dist -l 8424`), `apps/courier/e2e/courier.spec.ts`, `apps/courier/e2e/seed.ts`, `apps/courier/README.md`, `docs/adr/0009-courier-app.md`.
- Modify: `.github/workflows/ci.yml` (job `courier`: Node 20, `npm ci`, lint, typecheck, test), root `README.md` (courier app section, ADR link), `docs/how-it-works.pt-BR.md` (one section on the app and the GPS queue).

- [ ] **Step 1: e2e seed** — `seed.ts` creates a fresh courier via `POST /admin/couriers` (`Authorization: Bearer sandbox-admin-token`) and a shipment by publishing an `order.confirmed` record to Kafka through `docker compose exec -T kafka /opt/kafka/bin/kafka-console-producer.sh` (payload shape from `OrderConfirmed.java`; fresh order id per run).
- [ ] **Step 2: e2e test** `courier delivers a package`: sign in with the fresh key → Available shows the seeded seller → Claim → Confirm pickup → wait until "Last point sent" appears → `GET /tracking/{code}` has `currentPosition` → Mark delivered → "Delivered"; plus `wrong key is refused`. Run against `docker compose up -d` from this branch: PASS.
- [ ] **Step 3: Screenshots** at 390 and 1440 px of sign-in, deliveries (empty and with one), available, detail (assigned, on the way), failure reasons, delivered; inspect each and fix issues.
- [ ] **Step 4: Docs + CI**, commit `docs: courier app, ADR 0009 and CI job`.
