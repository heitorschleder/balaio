# U6 — Balaio courier app: icons, delivery cards, step timeline, app icon and splash — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The courier app (`balaio/apps/courier`, Expo SDK 58) gets the "visual richness" pass: Lucide icons on tabs, actions and statuses; a delivery card with the address and a status chip; a step timeline on the shipment screen (claimed → picked up → delivered, or → delivery failed); large primary actions; empty states with an icon and a real action; the Balaio mark on sign-in; its own app icon and splash.

**Architecture:** Presentation-only. No API change: the courier API has no per-step timestamps, so the timeline shows step states (done / current / next) and only the current step's time (`updatedAt`). Domain mapping lives in pure, unit-tested functions (`ui/status.ts` for status → label/tone/icon, `ui/timeline.ts` for status → steps). Icons go through one wrapper (`ui/Icon.tsx`) that fixes the size scale and stroke (1.75, as Trama) and gives each icon either an accessible name or hides it. The mark is the web's `BalaioMark` redrawn with `react-native-svg`. App icon, Android adaptive layers, favicon and splash PNGs are rendered from one SVG by a script using the Playwright Chromium already installed for e2e (no new tool).

**Tech Stack:** Expo SDK 58, React Native 0.88, TypeScript strict, `lucide-react-native` 1.84.0 (exact; same Lucide release as Trama's `lucide-react`), `react-native-svg` 15.16.0 and `expo-splash-screen` ~58.0.15 (both via `npx expo install`), Jest + Testing Library, Playwright.

**Spec:** `docs/superpowers/plans/2026-11-29-roadmap-backlog.md` item U6, `docs/DESIGN-RULES.md` "Visual richness".

## Global Constraints

- One icon library (Lucide), sizes 16/20/24, stroke 1.75. An icon never carries meaning alone: it sits next to a visible label or has an accessible name.
- Tokens from `src/theme.ts` only; add elevation (`shadow` level 1) and `controlHeightLarge = 56` there. No gradients, glows or emoji.
- Status chips keep their text; the icon is extra.
- Empty states say what is missing and offer a real action (Deliveries empty → "See available packages" switches to the Available tab).
- Copy DESIGN-RULES "Visual richness" into `balaio/CLAUDE.md` if missing (U3 did it; verify).
- PR body: before/after screenshots (390 and 1440 px); re-record `docs/images/demo-courier.gif` (`npm run demo`, needs both stacks) or say why not.
- Node 22 on PATH (`~/.nvm/versions/node/v22.23.2/bin`). Commits end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.

## Review Focus

- Accessibility names do not change for existing actions (e2e and demo select by role + name: "Claim package from …", "Confirm pickup", "Mark delivered", tab names "Deliveries"/"Available"). Icons inside buttons must not leak into the button's name.
- Timeline for every status, including `READY_FOR_PICKUP` (given back: no timeline) and `DELIVERY_FAILED` (last step is the failure, in the danger tone, with the reason). Unit test covers all five.
- Unknown status from a newer server must not crash the chip or the timeline (fallback: neutral tone, `CircleHelp` icon, raw status text).
- Generated icons are reproducible: running the script twice gives the same files; the script is documented in the README.

---

### Task 1: Dependencies, Icon wrapper, tokens

**Files:** `package.json`/lock (deps above), `app.json` (plugin added by `expo install`), `src/theme.ts`, create `src/ui/Icon.tsx`, `src/ui/Icon.test.tsx`.

- [ ] Test: `<Icon icon={Truck} label="On the way" />` is found by `getByLabelText('On the way')` with role image; without `label` it is hidden from accessibility (`accessibilityElementsHidden`/`importantForAccessibility="no-hide-descendants"`, not found by label). Size names map to 16/20/24.
- [ ] Run → FAIL; implement; → PASS. Commit.

### Task 2: Status mapping and chip

**Files:** create `src/ui/status.ts` (+test), rename `StatusLabel.tsx` → `StatusChip.tsx`; update imports in screens.

- `statusView(status): { text, tone, icon }`; READY_FOR_PICKUP → Clock, ASSIGNED → UserCheck, PICKED_UP → Truck, DELIVERED → CircleCheck, DELIVERY_FAILED → CircleX; unknown → neutral, CircleHelp, raw text.
- [ ] Test all five + unknown → FAIL → implement → PASS. Chip renders icon (hidden) + text. Commit.

### Task 3: Timeline

**Files:** create `src/ui/timeline.ts` (+test), `src/ui/StepTimeline.tsx`; use it in `ShipmentScreen`.

- `timelineSteps(status, failureReasonLabel?)` → `[{key, label, icon, state: 'done'|'current'|'next'|'failed'}]`: ASSIGNED → claimed current; PICKED_UP → claimed done, picked up current; DELIVERED → all done, delivered current-done; DELIVERY_FAILED → claimed, picked up done, last step "Delivery failed" failed; READY_FOR_PICKUP/unknown → `[]`.
- Component: vertical list, icon in a circle per step, connector line, label, a spoken state ("Claimed, done"). Current step shows `updatedAt` time.
- [ ] Unit test of the function for every status → FAIL → implement → PASS. Screen test: PICKED_UP shows "Picked up" step labelled current. Commit.

### Task 4: Buttons, cards, lists, empty states

**Files:** `src/ui/Button.tsx` (+`icon`, `size: 'regular'|'large'`), `src/ui/ListStates.tsx` (`EmptyState` with icon, text, optional action; `LoadError` with RotateCw), `src/screens/DeliveriesScreen.tsx` (DeliveryCard: seller with Store icon, MapPin address, items with Package icon, chip; card elevation; list with gap), `AvailableScreen.tsx` (MapPin district, Clock waiting since, Package items; Claim with PackagePlus), `ShipmentScreen.tsx` (sections with icons, large primary actions with icons, GPS panel with Navigation/WifiOff icon), tabs layout (Truck / PackageSearch tab icons, LogOut on sign-out), `SignInScreen.tsx` (mark + KeyRound adornment, LogIn on button).

- [ ] Tests first: Deliveries empty → "See available packages" button navigates to `/available`; button names unchanged (`Claim package from X`, `Confirm pickup`); `Button` with `icon` keeps its accessible name equal to the label. FAIL → implement → PASS. Existing suite green. Commit per screen.

### Task 5: Mark, app icon, splash

**Files:** create `src/ui/BalaioMark.tsx`; `scripts/app-icons.mjs` (renders `assets/brand/mark.svg` variants to `assets/icon.png` 1024, `android-icon-foreground.png`/`-background.png`/`-monochrome.png` 512 with 66% safe zone, `splash-icon.png`, `favicon.png` 48 via Playwright Chromium); `app.json` splash plugin `{ image: ./assets/splash-icon.png, imageWidth: 160, backgroundColor: '#f7f6f4' }`, adaptive icon background to accent; README section.

- [ ] Run script, inspect each PNG, run twice → no diff. `npx expo config --type public` shows the splash plugin. Commit.

### Task 6: Docs, screenshots, demo, review

- [ ] ADR 0013 (courier app visual pass: icon set, timeline without timestamps, generated icons); README layout section; `CLAUDE.md` Visual richness check.
- [ ] `npm run lint && npm run typecheck && npm test`; `npm run export:web && npm run e2e`; `SCREENSHOTS=1` at 390/1440, compare to before; `npm run demo` re-record.
- [ ] superpowers:requesting-code-review; fix findings; PR.
