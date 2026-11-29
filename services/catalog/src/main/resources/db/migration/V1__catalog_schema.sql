CREATE TABLE seller (
    id         UUID PRIMARY KEY,
    slug       TEXT NOT NULL UNIQUE CHECK (slug ~ '^[a-z0-9][a-z0-9-]{2,49}$'),
    name       TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Only the SHA-256 of each key is stored (ADR 0002).
CREATE TABLE seller_api_key (
    id          UUID PRIMARY KEY,
    seller_id   UUID NOT NULL REFERENCES seller (id),
    secret_hash TEXT NOT NULL UNIQUE,
    hint        TEXT NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Reference data: the marketplace's category tree (flat for now).
CREATE TABLE category (
    slug     TEXT PRIMARY KEY,
    name     TEXT NOT NULL,
    position INT  NOT NULL
);

INSERT INTO category (slug, name, position) VALUES
    ('cafe', 'Cafés e chás', 1),
    ('casa', 'Casa e decoração', 2),
    ('cozinha', 'Cozinha', 3),
    ('eletronicos', 'Eletrônicos', 4),
    ('esporte', 'Esporte e lazer', 5),
    ('ferramentas', 'Ferramentas', 6),
    ('moda', 'Moda', 7),
    ('papelaria', 'Papelaria', 8);

CREATE TABLE product (
    id            UUID PRIMARY KEY,
    seller_id     UUID NOT NULL REFERENCES seller (id),
    sku           TEXT NOT NULL,
    title         TEXT NOT NULL,
    description   TEXT NOT NULL DEFAULT '',
    category_slug TEXT NOT NULL REFERENCES category (slug),
    price_minor   BIGINT NOT NULL CHECK (price_minor > 0),
    currency      CHAR(3) NOT NULL CHECK (currency = 'BRL'),
    status        TEXT NOT NULL CHECK (status IN ('DRAFT', 'ACTIVE', 'ARCHIVED')),
    -- Optimistic lock (HTTP ETag) and the search index's external version.
    version       BIGINT NOT NULL DEFAULT 1,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (seller_id, sku)
);

CREATE INDEX product_seller_created_idx ON product (seller_id, created_at DESC);

-- Products whose search document is out of date (ADR 0003). One row per product: writes coalesce
-- by bumping generation, and the indexer deletes a row only if generation did not move meanwhile.
CREATE TABLE search_outbox (
    product_id      UUID PRIMARY KEY REFERENCES product (id),
    generation      BIGINT NOT NULL DEFAULT 1,
    attempts        INT NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_error      TEXT
);

CREATE INDEX search_outbox_due_idx ON search_outbox (next_attempt_at);
