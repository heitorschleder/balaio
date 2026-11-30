# X3b Balaio case study and study guide Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Give Balaio an English case study a hiring manager can read in ten minutes, and bring the Portuguese study guide up to date so the owner can defend every part of the project.

**Architecture:** Docs only, in `heitorschleder/balaio`. New `docs/case-study.md` (English), edits to `docs/how-it-works.pt-BR.md` (pt-BR), and a README link to the case study. Every claim cites code, a test, an ADR or a fact already recorded in the repo. Same structure as Vintém's case study (X3a, vintem#12), so the three showcases read alike.

**Tech Stack:** Markdown (GitHub-rendered).

**Spec:** `docs/superpowers/specs/2026-11-29-portfolio-roadmap-design.md` (§2 "Sinais de senioridade", anti-goal "código que o dono não consegue explicar")

## Global Constraints

- Public text in English; the study guide in Portuguese.
- No reference-company names, logos or visuals.
- `docs/DESIGN-RULES.md` §7: no marketing copy, no filler, never fabricate data. **Balaio has no load test**, so the case study has no load-test section and says so under limits; it does not invent numbers.
- No new diagrams; the case study links to the README's.
- The README keeps "Built with AI under the direction and review of Heitor Schleder".

## Review Focus

- A test or class named in either doc that does not exist → Task 3 greps every backticked `Class.method` and `*Test` name against `services/`.
- A number (10 checkouts / 3 units, 8 couriers, 7 s Kafka recovery, 15 min, 2 min, 30 s grace, 10^15 codes) that differs from the README/ADRs/tests → Task 3 lists each number with its source.
- A review finding described as fixed before merge when it was a follow-up PR (M2F) → Task 3 checks each finding against the journal/PR history.
- A relative link that breaks on GitHub → Task 3 resolves every relative link.
- The guide's "Visão geral" repeats the catalog sentence and omits web and courier app → Task 2 rewrites it with a map.

---

### Task 1: `docs/case-study.md`

**Files:** Create `docs/case-study.md`; modify `README.md` (one line beside the study-guide link).

Sections, in order:
1. **The problem** — a marketplace sandbox must not oversell, must charge once, must not lose a paid order on its way to shipping, and keeps sellers isolated. Out of scope: real goods, split payments, shopper accounts.
2. **What I built** — table of services/apps/libs, one line each; link README Demo and Architecture.
3. **Decisions that carry the system** — 5, each with context / choice / rejected / consequence / ADR: search as an outbox-fed projection with external versions (0003); checkout as an orchestrated saga with derived idempotency keys and a reconciler (0005); stock stays in orders, with a movement ledger and delta adjustments (0007); order events over Kafka via the vendored outbox and an inbox (0008); claims as conditional UPDATEs, GPS keyed by device time, address hidden from public view (0009/0010).
4. **How I know it works** — table: claim → test → what it does. Uses `CheckoutConcurrencyTest.tenBuyersThreeUnits`, `ProductConcurrencyTest.parallelUpdatesWithSameVersion`, `CardPaymentTest.doubleClickInParallel`, `PaymentRecoveryTest.lostAuthorizeResponseIsFoundByDescription`, `CardPaymentTest.vintemDownGives503ThenSameKeySucceeds`, `SearchIndexerTest.staleVersionNeverWins`, `SearchIndexerTest.updateDuringFlightSurvives`, `SearchUnavailableTest`, `OrderEventsTest.paidOrderPublishesOneConfirmedEvent`, `ShipmentCreationTest.duplicateDeliveryCreatesOnce`, `CourierFlowTest.parallelClaimsHaveOneWinner`, `PositionTest.resentAndOutOfOrderBatches`, `TrackingApiTest.publicViewHidesAddress`, `ProductApiTest.sellersCannotSeeEachOthersProducts`. Plus web/courier test suites in one paragraph.
5. **What review caught** — M2F reconciler poison order + Java vs Postgres UUID order deadlock; resend vs abandon race; Pix for a cancelled order; M1 `/%73eller` auth bypass; M3 Kafka logs in `/tmp`; M3 socket racing last status; M3 tracking codes in the available list. Each: symptom, cause, fix, test. Says which were follow-ups.
6. **Limits and next steps** — no load test; one shipping instance for sockets; one Vintém merchant (no split); capabilities instead of shopper accounts; lookup by description; shared operator token; foreground-only sandbox GPS; the 30 s grace vs SDK timeout coupling.
7. **How this was built.**

- [ ] Step 1: Write the file.
- [ ] Step 2: README: add `Case study: [docs/case-study.md](docs/case-study.md).` beside the study-guide line.
- [ ] Step 3: Commit `docs: case study`.

### Task 2: Study guide update

**Files:** Modify `docs/how-it-works.pt-BR.md`

- [ ] Step 1: Rewrite "Visão geral" (remove the repeated sentence) and add a "Mapa" table: parte → pasta → seção do guia → ADRs, covering catalog, orders, shipping, web, courier, libs.
- [ ] Step 2: Add "Roteiro de 5 minutos" — how to present Balaio in an interview, pointing to sections.
- [ ] Step 3: In "A saga do pedido", add "O que a revisão pegou (M2F)": poison order and per-item try/catch; UUID order (Java `UUID.compareTo` compares signed longs, Postgres compares bytes); resend wins over abandon; no Pix for cancelled orders. Tests: `ReconcilerIsolationTest`, `PaymentRecoveryTest.resendDuringAbandonWins`, `PaymentRecoveryTest.pixForACancelledOrderIsNotCreatedAgain`.
- [ ] Step 4: Commit `docs: study guide map, interview script and M2F fixes`.

### Task 3: Verification

- [ ] Step 1: Every backticked `Class.method` / `*Test` name in both docs exists in `services/` (script greps class and method).
- [ ] Step 2: Every relative link in both docs resolves to a file (or a README heading anchor).
- [ ] Step 3: Numbers match their sources (README, ADRs, tests).
- [ ] Step 4: `./gradlew build` not required (no code change); CI runs anyway.
