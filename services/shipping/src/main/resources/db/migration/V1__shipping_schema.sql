-- Couriers sign in with a sandbox API key; only its SHA-256 is stored.
CREATE TABLE courier (
    id           UUID PRIMARY KEY,
    name         TEXT NOT NULL,
    api_key_hash TEXT NOT NULL UNIQUE,
    key_hint     TEXT NOT NULL,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- One package per (order, seller), created from order.confirmed (ADR 0008). The address is a copy
-- taken at confirmation; items are what the seller has to hand over.
CREATE TABLE shipment (
    id             UUID PRIMARY KEY,
    tracking_code  TEXT NOT NULL UNIQUE,
    order_id       UUID NOT NULL,
    seller_id      UUID NOT NULL,
    seller_name    TEXT NOT NULL,
    recipient      TEXT NOT NULL,
    street         TEXT NOT NULL,
    number         TEXT NOT NULL,
    complement     TEXT,
    district       TEXT NOT NULL,
    city           TEXT NOT NULL,
    state          CHAR(2) NOT NULL,
    postal_code    CHAR(8) NOT NULL,
    items          JSONB NOT NULL,
    status         TEXT NOT NULL CHECK (status IN ('READY_FOR_PICKUP', 'ASSIGNED', 'PICKED_UP', 'DELIVERED', 'DELIVERY_FAILED')),
    courier_id     UUID REFERENCES courier (id),
    failure_reason TEXT,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (order_id, seller_id)
);

CREATE INDEX shipment_ready_idx ON shipment (created_at) WHERE status = 'READY_FOR_PICKUP';
CREATE INDEX shipment_courier_idx ON shipment (courier_id) WHERE status IN ('ASSIGNED', 'PICKED_UP');

-- The timeline shown to the buyer: one row per status the shipment reached.
CREATE TABLE shipment_event (
    id          BIGSERIAL PRIMARY KEY,
    shipment_id UUID NOT NULL REFERENCES shipment (id),
    status      TEXT NOT NULL,
    note        TEXT,
    occurred_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX shipment_event_shipment_idx ON shipment_event (shipment_id, id);

-- GPS points sent by the courier app. Keyed by the time the device recorded them, so a resent batch
-- adds nothing and points that arrive out of order still sort correctly.
CREATE TABLE courier_position (
    shipment_id UUID NOT NULL REFERENCES shipment (id),
    recorded_at TIMESTAMPTZ NOT NULL,
    lat         DOUBLE PRECISION NOT NULL CHECK (lat BETWEEN -90 AND 90),
    lng         DOUBLE PRECISION NOT NULL CHECK (lng BETWEEN -180 AND 180),
    accuracy_m  REAL CHECK (accuracy_m >= 0),
    received_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (shipment_id, recorded_at)
);

-- Tables of the vendored reliability starter (libs/reliability), copied from its schema-postgresql.sql.
-- Shipping uses the inbox to drop redelivered order events (ADR 0007).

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
