# Balaio

A multi-seller marketplace sandbox: sellers list products, shoppers search them, and (in later
items) carts check out through the Vintém payments sandbox and orders ship with live tracking.
Nothing here sells real goods. This repository is a portfolio project.

Status: the catalog service is in place. It has sellers with API keys, products with optimistic
locking, and Portuguese full-text search with filters and facets on OpenSearch. Checkout, orders,
inventory, shipments and the apps come next.

## Architecture

```
services/catalog   Spring Boot 3.5, Java 21, Postgres 16, Flyway, OpenSearch 2.19
```

```
operator ──HTTP (admin token)──▶ catalog ──▶ catalog DB (source of truth)
seller   ──HTTP (API key)──────▶    │            └── search_outbox
shopper  ──HTTP──────────────────▶  │                     │
                                    │        indexer (leases rows, bulk, external versions)
                                    └── /search ──▶ OpenSearch alias "products" ◀──┘
```

Postgres holds sellers and products. Every product write also marks the product in `search_outbox`,
in the same transaction. A background indexer reads the current product state and writes it to
OpenSearch, using the product's version as the document version. A slow or repeated batch cannot
overwrite a newer document. When OpenSearch is down, writes and product pages keep working, search
answers 503, and the backlog drains when it comes back.

- [ADR 0001](docs/adr/0001-product-name-and-repo-layout.md): product name and monorepo layout
- [ADR 0002](docs/adr/0002-sellers-products-and-optimistic-locking.md): sellers, API keys, SKUs and `If-Match`
- [ADR 0003](docs/adr/0003-search-projection.md): search as a projection fed by an outbox

A study guide in Portuguese explains each part: [docs/how-it-works.pt-BR.md](docs/how-it-works.pt-BR.md).

## Run locally

Needs Docker. OpenSearch takes about 20 seconds to become healthy on first start.

```bash
docker compose up --build
```

The catalog listens on `localhost:8420` (`CATALOG_PORT` changes it). The sandbox loads a sample
catalog: three sample sellers and 41 sample products, all labeled "(sample)". OpenSearch is not
published to the host.

| Sample seller | API key |
|---|---|
| Casa Aroma (sample) | `bk_test_SampleCasaAromaSandbox0000000001` |
| Oficina Norte (sample) | `bk_test_SampleOficinaNorteSandbox0000002` |
| Fio & Trama (sample) | `bk_test_SampleFioETramaSandbox0000000003` |

The operator token is `sandbox-admin-token`. These are sandbox values for a local stack only.

### Walkthrough

Search, with a typo and a category filter. The category facet still counts the other categories.

```bash
curl -s 'localhost:8420/search?q=furadera'
curl -s 'localhost:8420/search?q=cafe&category=cozinha&sort=price_asc'
curl -s 'localhost:8420/categories'
curl -s 'localhost:8420/sellers/casa-aroma'
```

List a product as a seller. It starts as a draft, so search does not show it yet.

```bash
KEY='Authorization: Bearer bk_test_SampleCasaAromaSandbox0000000001'
curl -si -X POST localhost:8420/seller/products -H "$KEY" -H 'Content-Type: application/json' \
  -d '{"sku":"CA-COZ-010","title":"Leiteira de inox 1 L","categorySlug":"cozinha","priceMinor":7490,"currency":"BRL"}'
# 201, ETag: "1", Location: /seller/products/<id>
```

Publish it. `PUT` replaces the product and needs the ETag you last read.

```bash
curl -si -X PUT localhost:8420/seller/products/<id> -H "$KEY" -H 'If-Match: "1"' \
  -H 'Content-Type: application/json' \
  -d '{"title":"Leiteira de inox 1 L","categorySlug":"cozinha","priceMinor":7490,"currency":"BRL","status":"ACTIVE"}'
# 200, ETag: "2". Sending If-Match: "1" again now gives 412 version-mismatch.

curl -s 'localhost:8420/search?q=leiteira'      # found within a second
curl -s 'localhost:8420/products/<id>'          # public product page, read from Postgres
```

Create a seller as the operator. The response shows the API key once.

```bash
curl -s -X POST localhost:8420/admin/sellers -H 'Authorization: Bearer sandbox-admin-token' \
  -H 'Content-Type: application/json' -d '{"slug":"nova-loja","name":"Nova Loja"}'
```

### API

| Method and path | Who | What |
|---|---|---|
| `GET /search` | anyone | `q`, `category`, `seller`, `minPrice`, `maxPrice`, `sort` (`relevance`, `price_asc`, `price_desc`, `newest`), `page`, `size` (1 to 50) |
| `GET /products/{id}` | anyone | Active products only |
| `GET /categories` | anyone | |
| `GET /sellers/{slug}` | anyone | Name and active product count |
| `POST /seller/products` | seller | `409 duplicate-sku` names the existing product |
| `GET /seller/products` | seller | `status`, `page`, `size` |
| `GET /seller/products/{id}` | seller | Returns an `ETag` |
| `PUT /seller/products/{id}` | seller | Needs `If-Match`; the SKU cannot change; omitting `status` keeps it |
| `POST /admin/sellers` | operator | 404 when no operator token is configured |

Errors are RFC 7807 `application/problem+json` with `type` `https://balaio.dev/problems/<slug>`.
Prices are integer cents (`priceMinor`) in BRL.

## Tests

```bash
./gradlew build
```

Integration tests start Postgres 16 and OpenSearch 2.19 with Testcontainers, so Docker must be running.
They cover tenancy (a seller cannot read or edit another seller's product), parallel edits with the
same `If-Match` (one wins, nine get 412), an edit landing while the indexer is mid-batch, stale
versions arriving after newer ones, OpenSearch being unreachable, and an index rebuilt from Postgres.

## Decisions

See [`docs/adr/`](docs/adr/).

---

Built with AI under the direction and review of Heitor Schleder.
