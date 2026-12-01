# Balaio Courier

The courier app for Balaio's shipping service: sign in with a courier key, claim a package waiting
for a courier, confirm pickup, send sandbox GPS points on the way, and mark it delivered or report a
failed delivery. React Native with Expo SDK 58, TypeScript strict. Design notes: [ADR 0010](../../docs/adr/0010-courier-app.md).

## Run it

It needs Node 22 (22.13 or newer; `nvm use` reads the root `.nvmrc`) and the shipping service from `docker compose up` (repository root).

```bash
cd apps/courier
npm ci
npm start          # Expo dev server: press i (iOS simulator), a (Android emulator) or w (web)
npm run web        # straight to the browser, on http://localhost:8424
```

The app reads the shipping address at build time from `EXPO_PUBLIC_SHIPPING_URL` (default
`http://localhost:8422`). An Android emulator reaches the host at `10.0.2.2`:

```bash
EXPO_PUBLIC_SHIPPING_URL=http://10.0.2.2:8422 npm start
```

Sign in with the sandbox sample courier, `ck_test_SampleCourierJoaoSandbox00000001`, or create one:

```bash
curl -s -X POST localhost:8422/admin/couriers -H 'Authorization: Bearer sandbox-admin-token' \
  -H 'Content-Type: application/json' -d '{"name": "Rita (sample)"}'
```

Packages appear in Available after an order is paid (see the root README, "Buy something").

## Tests

```bash
npm run lint && npm run typecheck && npm test    # unit and screen tests (Jest, Testing Library)
```

The end-to-end tests drive the web build against a running stack. They create their own courier and
publish their own `order.confirmed` events through the compose Kafka container, so no payment is needed:

```bash
docker compose up -d shipping          # from the repository root
npm run export:web
npm run e2e                            # set COMPOSE_PROJECT_NAME if the stack runs under another name
SCREENSHOTS=1 npm run e2e              # also saves every screen at 390 and 1440 px to e2e/screenshots/
```

## Demo recording

`npm run demo` records the GIF in the root README (`docs/images/demo-courier.gif`) at 390 px. A new
courier claims, picks up and delivers a package from a real order, paid by Pix through the Vintém
sandbox, so both stacks must be running. It needs the web build and ffmpeg:

```bash
npm run export:web
npm run demo
```

The recording should show only its own package. If earlier orders left packages waiting for a
courier (the web demo and the web e2e payment tests each leave one), the demo stops and says how
many. `DEMO_CLEAR_AVAILABLE=1 npm run demo` has a "Demo dispatcher (sample)" courier deliver them
first. That writes delivery events on those sandbox orders, which is why it is opt-in.

## App icon and splash

`assets/icon.png`, the Android adaptive layers, `favicon.png` and `splash-icon.png` are drawn from the
Balaio mark by a script (ADR 0013). The script keeps its own copy of the mark's paths: after changing
the mark, edit `MARK_PATHS` in `scripts/app-icons.mjs` (and `src/ui/BalaioMark.tsx`), then run:

```bash
node scripts/app-icons.mjs     # uses the Chromium installed for the e2e tests (npx playwright install chromium)
```

## Layout

```
src/app/        routes (Expo Router): sign-in, the two tabs, the shipment screen
src/screens/    screens and their tests
src/api/        typed client for /courier/shipments/**; problem responses become ApiError
src/gps/        sandbox route, the offline position queue and the hook that drives them
src/session/    courier key storage, session context, error messages
src/ui/         Icon (Lucide), buttons, status chips, the step timeline, empty states, the Balaio mark;
                tokens in src/theme.ts match apps/web
scripts/        app-icons.mjs: app icon, adaptive icon, favicon and splash from the mark
```
