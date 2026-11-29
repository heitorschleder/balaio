# M1 — Catalog, Sellers and Search Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The first service of the Market showcase: a multi-seller catalog (sellers with API keys,
products with optimistic locking) and full-text product search with facets on OpenSearch, kept in
sync through a Postgres outbox, runnable with `docker compose up`.

**Architecture:** New monorepo `heitorschleder/balaio` (Market's product name: **Balaio**, a woven
market basket; ADR 0001). First service `services/catalog` (Spring Boot, `JdbcClient`, explicit SQL,
same conventions as `vintem`). Postgres is the source of truth. Every product write upserts a row in
`search_outbox` in the same transaction; an in-service indexer leases rows, reads the current product
state and bulk-indexes it into OpenSearch with **external versioning** (product `version`), so retries
and races can never regress a document. Search reads only OpenSearch; product pages read Postgres.

**Tech Stack:** Java 21 toolchain, Spring Boot 3.5.16, Gradle 9.5.1 wrapper (Kotlin DSL), Postgres 16,
Flyway, OpenSearch 2.19.3 (security plugin off, local only), Spring `RestClient` + Jackson (no
OpenSearch client library: the queries stay visible as JSON), Testcontainers, Awaitility.

**Spec:** `docs/superpowers/specs/2026-11-29-portfolio-roadmap-design.md` (Vitrine 2 — Market) and the
backlog item M1 in `docs/superpowers/plans/2026-11-29-roadmap-backlog.md`.

## Global Constraints

- Java 21 LTS target (toolchain), Spring Boot 3.x, Gradle Kotlin DSL, Postgres 16.
- Money as integer minor units (`long priceMinor` + ISO 4217 `currency`), never floating point. M1 accepts `BRL` only (checkout settles through Pay in BRL).
- Fresh clone → `docker compose up` + README steps work with no manual setup (Flyway, seed data, index created and backfilled by the service).
- Public text in English; `docs/how-it-works.pt-BR.md` in Portuguese. Sample catalog content is Portuguese (Brazilian marketplace), labeled "(sample)".
- No brand/name/logo of reference companies. README: "Built with AI under the direction and review of Heitor Schleder".
- Every commit ends with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- `CLAUDE.md` (DESIGN-RULES) binding: no dead code, no silenced errors, no premature abstractions.
- Ports: catalog on host `8420`. OpenSearch is not published to the host.

## Review Focus

1. Two sellers editing the same product concurrently (10 parallel `PUT`s with the same `If-Match`) → exactly one 200, nine 412, `version` incremented once. (Task 3 test)
2. A product updated while the indexer is mid-flight on its previous version → the outbox row survives the in-flight completion and the index ends on the newest version. (Task 4 test)
3. OpenSearch down → product writes still succeed, outbox rows are kept with `attempts`/`last_error`/backoff, `/search` answers 503 `search-unavailable` with `Retry-After`. (Task 4 + Task 5 tests)
4. Same SKU posted twice by one seller (double-click / retry) → one product, second call 409 `duplicate-sku` naming the existing id; the same SKU at another seller is allowed. (Task 3 test)
5. Seller A reading or editing seller B's product → 404 (never 403, ids reveal nothing); non-`ACTIVE` products never appear in public `GET /products/{id}` or `/search`. (Task 3 + Task 5 tests)

---

## Domain decisions (apply to all tasks)

- Problem types: `https://balaio.dev/problems/<slug>`. Slugs: `validation`, `unauthenticated`, `not-found`, `seller-exists`, `duplicate-sku`, `unknown-category`, `unsupported-currency`, `precondition-required` (428), `version-mismatch` (412), `search-unavailable` (503), `internal`.
- `CatalogException(slug, HttpStatus, detail)` + `ProblemHandler` copied in shape from `vintem/services/payments/.../error/` (same handler overrides: body validation → 422 joined field errors, unreadable JSON → 422, type mismatch → 422, unexpected → 500 `internal`).
- Seller API keys: `bk_test_` + 32 alphanumerics, SHA-256 stored + 4-char hint (same reasoning as vintem ADR 0006). Admin API: `Authorization: Bearer <CATALOG_ADMIN_TOKEN>`; with no token configured `/admin/**` answers 404.
- Product `status`: `DRAFT` (default), `ACTIVE`, `ARCHIVED`. Only `ACTIVE` is public. Products are never deleted (orders in M2 will reference them).
- `sku` matches `^[A-Za-z0-9._-]{1,64}$`, unique per seller, immutable. `title` 3–120 chars, `description` ≤ 5000, `priceMinor` 1..1_000_000_000.
- `version` starts at 1 and increments on every update; it is the HTTP `ETag` (`"<version>"`) and the OpenSearch external version.
- Categories are reference data seeded in `V1` (not sample data): `cafe` Cafés e chás, `casa` Casa e decoração, `cozinha` Cozinha, `eletronicos` Eletrônicos, `esporte` Esporte e lazer, `ferramentas` Ferramentas, `moda` Moda, `papelaria` Papelaria.

## File Structure (`~/projects/portfolio/balaio`)

```
settings.gradle.kts, gradlew*, gradle/wrapper/        root build (wrapper 9.5.1), include services:catalog
services/catalog/build.gradle.kts, Dockerfile
services/catalog/src/main/java/dev/balaio/catalog/
  CatalogApplication.java                              @EnableScheduling
  error/    CatalogException.java ProblemHandler.java
  seller/   Seller.java SellerRepository.java SellerService.java ApiKeys.java
            AdminController.java SellerController.java SellerAuthFilter.java CurrentSeller.java
  product/  Product.java ProductStatus.java ProductRequest.java ProductRepository.java ProductService.java
            SellerProductController.java PublicProductController.java Category.java CategoryRepository.java
            CategoryController.java
  search/   SearchOutbox.java OpenSearchClient.java SearchIndex.java SearchIndexer.java
            ProductDocument.java SearchQuery.java SearchResult.java SearchService.java SearchController.java
services/catalog/src/main/resources/
  application.yml
  db/migration/V1__catalog_schema.sql
  db/seed/R__sample_catalog.sql
  opensearch/products-index.json                       settings + mappings
services/catalog/src/test/java/dev/balaio/catalog/...  IntegrationTestBase + tests per task
compose.yaml, .github/workflows/ci.yml
docs/adr/0001-product-name-and-repo-layout.md
docs/adr/0002-sellers-products-and-optimistic-locking.md
docs/adr/0003-search-projection.md
docs/how-it-works.pt-BR.md, README.md
```

### Task 1: Repo, build skeleton, schema, test base

**Files:** repo from template; root Gradle files; `services/catalog/build.gradle.kts`; `CatalogApplication.java`; `application.yml`; `V1__catalog_schema.sql`; `.github/workflows/ci.yml`; test `IntegrationTestBase.java`, `CatalogApplicationTest.java`.

**Interfaces:** Produces `abstract class IntegrationTestBase` — `@SpringBootTest(webEnvironment = RANDOM_PORT)`; singleton containers started in a static block: `PostgreSQLContainer("postgres:16-alpine")` and `GenericContainer("opensearchproject/opensearch:2.19.3")` (env `discovery.type=single-node`, `DISABLE_SECURITY_PLUGIN=true`, `DISABLE_INSTALL_DEMO_CONFIG=true`, `OPENSEARCH_JAVA_OPTS=-Xms512m -Xmx512m`, wait on `GET /_cluster/health` 200); `@DynamicPropertySource` sets datasource and `catalog.search.url`; `catalog.admin-token=test-admin-token`; protected `RestClient api()` bound to the random port (no exception on 4xx/5xx), `JdbcClient jdbc`.

- [ ] Create repo: `cd ~/projects/portfolio && gh repo create heitorschleder/balaio --private --template heitorschleder/repo-template --clone`; branch `m1-catalog-search`.
- [ ] Gradle: copy wrapper from vintem (9.5.1), foojay plugin in settings, `services/catalog` deps as vintem payments minus Kafka/OTel/pix/ledger, plus `org.testcontainers:postgresql`, `org.awaitility:awaitility`. `bootJar` → `catalog.jar`.
- [ ] Schema `V1__catalog_schema.sql`:
  - `seller(id UUID PK, slug TEXT UNIQUE NOT NULL CHECK (slug ~ '^[a-z0-9][a-z0-9-]{2,49}$'), name TEXT NOT NULL, created_at TIMESTAMPTZ NOT NULL DEFAULT now())`
  - `seller_api_key(id UUID PK, seller_id UUID NOT NULL REFERENCES seller, secret_hash TEXT UNIQUE NOT NULL, hint TEXT NOT NULL, created_at TIMESTAMPTZ NOT NULL DEFAULT now())`
  - `category(slug TEXT PK, name TEXT NOT NULL, position INT NOT NULL)` + the 8 rows from Domain decisions.
  - `product(id UUID PK, seller_id UUID NOT NULL REFERENCES seller, sku TEXT NOT NULL, title TEXT NOT NULL, description TEXT NOT NULL DEFAULT '', category_slug TEXT NOT NULL REFERENCES category, price_minor BIGINT NOT NULL CHECK (price_minor > 0), currency CHAR(3) NOT NULL CHECK (currency = 'BRL'), status TEXT NOT NULL CHECK (status IN ('DRAFT','ACTIVE','ARCHIVED')), version BIGINT NOT NULL DEFAULT 1, created_at, updated_at TIMESTAMPTZ NOT NULL DEFAULT now(), UNIQUE (seller_id, sku))`; index `(seller_id, created_at DESC)`.
  - `search_outbox(product_id UUID PK REFERENCES product, generation BIGINT NOT NULL DEFAULT 1, attempts INT NOT NULL DEFAULT 0, next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT now(), last_error TEXT)`; index `(next_attempt_at)`.
- [ ] Test `contextLoadsAndMigrates`: `select count(*) from category` = 8. Run `./gradlew test` → PASS.
- [ ] CI: setup-java temurin 21, `gradle/actions/setup-gradle@v4`, `./gradlew build`. Commit.

### Task 2: Sellers and API keys

**Interfaces:** `record Seller(UUID id, String slug, String name, Instant createdAt)`; `SellerService.create(String slug, String name) -> CreatedSeller(Seller seller, String apiKey)`; `SellerRepository.findByApiKeyHash(String) -> Optional<Seller>`, `findBySlug(String)`; `ApiKeys.generate()/looksValid/hash/hint` (prefix `bk_test_`); `SellerAuthFilter` guards `/seller/**` only and sets request attribute `CurrentSeller.ATTRIBUTE`; controllers read it with `@RequestAttribute(CurrentSeller.ATTRIBUTE) Seller seller`.

- [ ] Unit `ApiKeysTest`: generated key matches `bk_test_[A-Za-z0-9]{32}`, `looksValid` false for `vk_test_…`, hash is 64 hex chars and stable.
- [ ] Integration `SellerApiTest`:
  - `POST /admin/sellers {"slug":"casa-aroma","name":"Casa Aroma"}` with admin bearer → 201, `Location: /sellers/casa-aroma`, body `{seller:{id,slug,name}, apiKey}`; same slug again → 409 `seller-exists`; slug `"X"` → 422 `validation`; wrong/missing admin token → 401 `unauthenticated`.
  - `GET /sellers/casa-aroma` (no auth) → 200 `{id, slug, name, activeProducts: 0}`; unknown slug → 404 `not-found`.
  - `GET /seller/products` without key, with malformed key, with well-formed unknown key → 401 + `WWW-Authenticate: Bearer`; with the created key → 200.
- [ ] Integration `AdminDisabledTest` (own context, `catalog.admin-token=` empty) → `POST /admin/sellers` → 404.
- [ ] Implement (admin check inside `AdminController` via a small private method comparing with `MessageDigest.isEqual`). Tests PASS. Commit.

### Task 3: Products (seller API, public read, categories, outbox enqueue)

**Interfaces:** `record Product(UUID id, UUID sellerId, String sku, String title, String description, String categorySlug, long priceMinor, String currency, ProductStatus status, long version, Instant createdAt, Instant updatedAt)`; `record ProductRequest(String sku, String title, String description, String categorySlug, Long priceMinor, String currency, ProductStatus status)` (Bean Validation; `sku` required on create and must be absent or equal on update); `ProductService.create(Seller, ProductRequest) -> Product`, `update(Seller, UUID id, long expectedVersion, ProductRequest) -> Product`, `getOwn(Seller, UUID) -> Product`, `listOwn(Seller, ProductStatus|null, int page, int size) -> List<Product>`, `getPublic(UUID) -> Product`; `SearchOutbox.enqueue(UUID productId)` (Task 3 creates it with only this method; Task 4 adds the rest):

```sql
INSERT INTO search_outbox (product_id) VALUES (?)
ON CONFLICT (product_id) DO UPDATE
  SET generation = search_outbox.generation + 1, attempts = 0, next_attempt_at = now(), last_error = NULL
```

Endpoints: `POST /seller/products` → 201 + `Location` + `ETag`; `GET /seller/products?status&page=1&size=20` → `{items, page, size}`; `GET /seller/products/{id}` → 200 + `ETag`; `PUT /seller/products/{id}` (full replacement, `If-Match` required) → 200 + new `ETag`; `GET /products/{id}` → public view `{id, sku, title, description, category:{slug,name}, priceMinor, currency, seller:{id,slug,name}, updatedAt}`; `GET /categories` → `[{slug, name}]` by position.

Update SQL: `UPDATE product SET … , version = version + 1, updated_at = now() WHERE id = ? AND seller_id = ? AND version = ?`; 0 rows → own product exists ? 412 `version-mismatch` (detail names the current version) : 404.

- [ ] Integration `ProductApiTest`:
  - create `{"sku":"CAF-001","title":"Cafeteira italiana 6 xícaras","categorySlug":"cozinha","priceMinor":18990,"currency":"BRL"}` → 201, `ETag: "1"`, status `DRAFT`, one `search_outbox` row with generation 1.
  - same sku again → 409 `duplicate-sku` whose detail contains the first id; same sku from a second seller → 201.
  - `categorySlug:"nope"` → 422 `unknown-category`; `currency:"USD"` → 422 `unsupported-currency`; `priceMinor:0` → 422 `validation`; `sku:"a b"` → 422 `validation`.
  - `PUT` without `If-Match` → 428 `precondition-required`; `If-Match: "9"` → 412 `version-mismatch`; `If-Match: "1"` with `status:"ACTIVE"`, price 17990 → 200, `ETag: "2"`, outbox generation 2; changing `sku` → 422 `validation`.
  - seller B `GET`/`PUT` seller A's product → 404 `not-found`.
  - public `GET /products/{id}`: `DRAFT` → 404; after `ACTIVE` → 200 with seller and category names; after `ARCHIVED` → 404.
  - `GET /seller/products?status=ACTIVE` lists only active ones, newest first; `size=0` → 422.
  - `GET /categories` → 8 items, first `cafe`.
- [ ] `ProductConcurrencyTest.parallelUpdatesWithSameVersion`: 10 threads `PUT` with `If-Match: "1"` → exactly one 200, nine 412, DB `version` = 2.
- [ ] Implement (create catches `DuplicateKeyException` on `(seller_id, sku)` and looks the existing id up). Tests PASS. Commit.

### Task 4: Search index and indexer

**Interfaces:**
- `OpenSearchClient` (wraps `RestClient` on `catalog.search.url`, connect timeout 2 s, read 5 s): `boolean aliasExists(String)`, `void createIndex(String name, String alias, String settingsJson)`, `BulkOutcome bulkIndex(String alias, List<ProductDocument>)` returning per-id success/failure, `JsonNode search(String alias, JsonNode body)`. Any I/O or 5xx → `SearchUnavailableException`.
- `record ProductDocument(UUID id, long version, String title, String description, String categorySlug, String categoryName, UUID sellerId, String sellerSlug, String sellerName, long priceMinor, String currency, String status, Instant createdAt)`.
- `SearchIndex.ensure() -> boolean` — if alias `products` is missing: create `products-v1` from `opensearch/products-index.json` with alias `products`, then backfill `INSERT INTO search_outbox (product_id) SELECT id FROM product ON CONFLICT … (same upsert)`; returns false when OpenSearch is unreachable.
- `SearchOutbox` adds `List<Claim> claim(int limit, Duration lease)`, `void complete(Claim)`, `void fail(Claim, String error)`; `record Claim(UUID productId, long generation, int attempts)`.
- `SearchIndexer.runOnce() -> int` (claimed count); `@Scheduled(fixedDelayString = "${catalog.search.indexer-delay:500ms}")` calls `ensure()` until it succeeds once, then `runOnce()`. `catalog.search.indexer-enabled=false` disables the schedule (used by tests that drive `runOnce()` by hand).

Claim / complete / fail:

```sql
-- claim: lease commits immediately; no lock is held during the HTTP call
UPDATE search_outbox SET next_attempt_at = now() + :lease
WHERE product_id IN (SELECT product_id FROM search_outbox WHERE next_attempt_at <= now()
                     ORDER BY next_attempt_at LIMIT :limit FOR UPDATE SKIP LOCKED)
RETURNING product_id, generation, attempts
-- complete: a write that happened meanwhile bumped generation, so its row survives
DELETE FROM search_outbox WHERE product_id = :id AND generation = :generation
-- fail: backoff min(2^attempts, 300) seconds
UPDATE search_outbox SET attempts = attempts + 1, last_error = :error,
       next_attempt_at = now() + make_interval(secs => least(power(2, attempts + 1), 300))
WHERE product_id = :id AND generation = :generation
```

Index call: `_bulk` with `{"index":{"_id":id,"version":version,"version_type":"external"}}`; an item 409 (`version_conflict_engine_exception`) means the index already has this or a newer version → success. All products are indexed (any status); search filters `status = ACTIVE`, so archiving needs no delete and no tombstones.

`products-index.json`: analyzer `catalog_text` = standard tokenizer → `lowercase` → `light_portuguese` stemmer → `asciifolding` (order may change if the tests below demand it). Fields: `title`, `description`, `categoryName`, `sellerName` as `text` with `catalog_text`; `title.raw`, `categoryName.raw`, `sellerName.raw` keyword sub-fields; `categorySlug`, `sellerId`, `sellerSlug`, `status`, `currency`, `id` keyword; `priceMinor` long; `createdAt` date; `dynamic: strict`.

- [ ] Integration `SearchIndexerTest` (`indexer-enabled=false`):
  - `indexesActiveProduct`: create + activate a product, `runOnce()` → outbox empty, `GET products/_doc/{id}` has `_version` 2 and `status` ACTIVE.
  - `updateDuringFlightSurvives`: enqueue, `claim()`, then `PUT` the product (generation bumps), then `complete(claim)` → row still present; next `runOnce()` indexes version 3; outbox empty.
  - `staleVersionNeverWins`: index v2 by hand-written bulk, then bulk the v1 document → v2 stays (409 treated as success).
  - `unreachableOpenSearchKeepsRows`: a `SearchIndexer` built with an `OpenSearchClient` on `http://127.0.0.1:1` → `runOnce()` returns normally; row has `attempts` 1, `last_error` not null, `next_attempt_at` > now.
  - `ensureBackfills`: delete the index `products-v1` by hand, `ensure()` → index recreated and every product id is in the outbox.
- [ ] Implement. Tests PASS. Commit.

### Task 5: Search API

**Interfaces:** `GET /search?q&category&seller&minPrice&maxPrice&sort&page=1&size=20` → `SearchResult {items:[{id, title, priceMinor, currency, category:{slug,name}, seller:{id,slug,name}}], total, page, size, facets:{categories:[{slug,name,count}], sellers:[{slug,name,count}]}}`. `SearchQuery.from(params)` validates: `size` 1–50, `page ≥ 1`, `page*size ≤ 1000`, `minPrice ≤ maxPrice`, both ≥ 0, `sort ∈ relevance|price_asc|price_desc|newest` (default `relevance` with `q`, `newest` without), `q` ≤ 200 chars → else 422 `validation`. `SearchService.search(SearchQuery) -> SearchResult`.

Query shape: `query.bool.filter = [status ACTIVE]` + `must = multi_match(q; title^3, description, categoryName, sellerName; fuzziness AUTO; operator and)` when `q`; price range in `filter`. Category and seller filters go in `post_filter`; facet `categories` = filter agg (seller filter only) → terms `categorySlug`; facet `sellers` = filter agg (category filter only) → terms `sellerSlug` size 10, each with a sub-agg `name` = terms size 1 on `categoryName.raw` / `sellerName.raw` for the display name. Sorts tie-break on `id`. `SearchUnavailableException` → 503 `search-unavailable`, `Retry-After: 5`.

- [ ] Integration `SearchApiTest` (indexer enabled; seeds its own sellers/products, waits with Awaitility until `/search` total matches):
  - `q=cafeteira` finds "Cafeteira italiana 6 xícaras"; `q=cafeteiras` (plural) finds it; `q=cafe` finds "Café torrado em grãos 500 g"; `q=furadera` (typo) finds "Furadeira de impacto 650 W".
  - `DRAFT` and `ARCHIVED` products never appear; archiving an indexed product removes it within the await.
  - `category=cozinha` → only cozinha items, but `facets.categories` still lists other categories with counts; `seller=` same for sellers facet.
  - `minPrice=10000&maxPrice=20000` bounds; `sort=price_asc` ascending; `sort=newest` without `q` newest first; page 2 with size 2 does not repeat page 1.
  - `size=51`, `page=0`, `page=51&size=20`, `minPrice=5&maxPrice=1`, `sort=cheap` → 422.
- [ ] Integration `SearchUnavailableTest` (own context, `catalog.search.url=http://127.0.0.1:1`, indexer disabled) → `GET /search?q=x` → 503 `search-unavailable` with `Retry-After`; `POST /seller/products` still 201.
- [ ] Implement. Tests PASS. Commit.

### Task 6: Run it — Dockerfile, compose, seed, docs

- [ ] `Dockerfile` as vintem ledger's (multi-stage temurin 21, non-root, copies `services`). `compose.yaml` (`name: balaio`): `postgres:16-alpine` (db `catalog`, healthcheck over TCP), `opensearch` (env as test base, `OPENSEARCH_JAVA_OPTS=-Xms512m -Xmx512m`, healthcheck `curl -fs localhost:9200/_cluster/health`, named volume), `catalog` on `${CATALOG_PORT:-8420}:8080`, `SPRING_FLYWAY_LOCATIONS=classpath:db/migration,classpath:db/seed`, `CATALOG_ADMIN_TOKEN=sandbox-admin-token`, healthcheck on `/actuator/health`.
- [ ] Seed `R__sample_catalog.sql` (fixed UUIDs, `ON CONFLICT DO NOTHING`, safe to re-run): 3 sellers "Casa Aroma (sample)" (café/cozinha), "Oficina Norte (sample)" (ferramentas/eletrônicos), "Fio & Trama (sample)" (casa/moda); one key each, `bk_test_` + 32 chars, documented in the README; ~40 `ACTIVE` products with realistic Portuguese titles and BRL prices, a few `DRAFT`; one outbox row per product. The index fills through the normal indexer.
- [ ] Verify: `docker compose up -d --build`; `curl localhost:8420/search?q=cafe` returns sample items with facets; create a product with a sample key, activate it, it shows up in search; `docker compose down -v`.
- [ ] Docs: README (what, architecture diagram in text, run, curl walkthrough, tests, AI credit), ADRs 0001–0003 (name/layout; sellers, keys, SKU uniqueness and `If-Match`; search projection: outbox + lease + generation + external versioning, status filter instead of deletes, eventual consistency, backfill on index creation, why no Kafka yet), `docs/how-it-works.pt-BR.md`. Commit.
