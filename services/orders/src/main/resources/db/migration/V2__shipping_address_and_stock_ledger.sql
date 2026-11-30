-- Where the order ships to (M3). Nullable because orders placed before M3 have no address; the
-- checkout API requires one.
ALTER TABLE customer_order
    ADD COLUMN ship_recipient   TEXT,
    ADD COLUMN ship_street      TEXT,
    ADD COLUMN ship_number      TEXT,
    ADD COLUMN ship_complement  TEXT,
    ADD COLUMN ship_district    TEXT,
    ADD COLUMN ship_city        TEXT,
    ADD COLUMN ship_state       CHAR(2),
    ADD COLUMN ship_postal_code CHAR(8);

-- Every change to stock.available, and every sale, in order (ADR 0006). delta is the change to
-- available; a sale moves reserved units out without changing available, so its delta is 0.
CREATE TABLE stock_movement (
    id              BIGSERIAL PRIMARY KEY,
    product_id      UUID NOT NULL,
    kind            TEXT NOT NULL CHECK (kind IN ('SET', 'ADJUSTED', 'RESERVED', 'RELEASED', 'SOLD')),
    delta           INT  NOT NULL,
    available_after INT  NOT NULL,
    order_id        UUID,
    reason          TEXT,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX stock_movement_product_idx ON stock_movement (product_id, id DESC);

-- Tables of the vendored reliability starter (libs/reliability), copied from its schema-postgresql.sql:
-- idempotent admin writes and the transactional outbox (ADR 0007).

CREATE TABLE IF NOT EXISTS idempotency_record (
    scope           TEXT        NOT NULL,
    key             TEXT        NOT NULL,
    request_hash    TEXT        NOT NULL,
    status          TEXT        NOT NULL CHECK (status IN ('IN_PROGRESS', 'DONE')),
    response_status INT,
    -- TEXT, not JSONB: jsonb reorders keys, and a replay must be byte-identical to the first response.
    response_body   TEXT,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (scope, key)
);

CREATE TABLE IF NOT EXISTS outbox_message (
    id           BIGSERIAL PRIMARY KEY,
    message_id   UUID        NOT NULL UNIQUE,
    topic        TEXT        NOT NULL,
    message_key  TEXT,
    type         TEXT        NOT NULL,
    payload      TEXT        NOT NULL,
    headers      JSONB       NOT NULL DEFAULT '{}',
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    published_at TIMESTAMPTZ,
    attempts     INT         NOT NULL DEFAULT 0,
    last_error   TEXT
);

CREATE INDEX IF NOT EXISTS outbox_message_unpublished ON outbox_message (id) WHERE published_at IS NULL;

CREATE TABLE IF NOT EXISTS inbox_message (
    consumer    TEXT        NOT NULL,
    message_id  TEXT        NOT NULL,
    received_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (consumer, message_id)
);
