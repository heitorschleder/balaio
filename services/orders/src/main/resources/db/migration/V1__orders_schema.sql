-- A cart is a capability: whoever holds its id can fill and check it out (no shopper accounts yet).
CREATE TABLE cart (
    id         UUID PRIMARY KEY,
    status     TEXT NOT NULL CHECK (status IN ('OPEN', 'CHECKED_OUT')),
    order_id   UUID,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE cart_item (
    cart_id    UUID NOT NULL REFERENCES cart (id),
    product_id UUID NOT NULL,
    quantity   INT  NOT NULL CHECK (quantity BETWEEN 1 AND 10),
    added_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (cart_id, product_id)
);

-- Units that can still be sold. Reserved units are already subtracted (ADR 0005).
CREATE TABLE stock (
    product_id UUID PRIMARY KEY,
    available  INT NOT NULL CHECK (available >= 0),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE customer_order (
    id                 UUID PRIMARY KEY,
    cart_id            UUID NOT NULL UNIQUE REFERENCES cart (id),
    status             TEXT NOT NULL CHECK (status IN ('AWAITING_PAYMENT', 'PAYMENT_PENDING', 'CONFIRMED', 'CANCELLED')),
    buyer_name         TEXT NOT NULL,
    buyer_email        TEXT NOT NULL,
    total_minor        BIGINT NOT NULL CHECK (total_minor > 0),
    currency           CHAR(3) NOT NULL CHECK (currency = 'BRL'),
    current_attempt_id UUID,
    decline_reason     TEXT,
    cancel_reason      TEXT CHECK (cancel_reason IN ('EXPIRED', 'BUYER_CANCELLED')),
    expires_at         TIMESTAMPTZ NOT NULL,
    created_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at         TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX customer_order_open_idx ON customer_order (expires_at)
    WHERE status IN ('AWAITING_PAYMENT', 'PAYMENT_PENDING');

-- Title and price as they were at checkout.
CREATE TABLE order_line (
    order_id         UUID NOT NULL REFERENCES customer_order (id),
    product_id       UUID NOT NULL,
    seller_id        UUID NOT NULL,
    seller_name      TEXT NOT NULL,
    sku              TEXT NOT NULL,
    title            TEXT NOT NULL,
    unit_price_minor BIGINT NOT NULL CHECK (unit_price_minor > 0),
    quantity         INT NOT NULL CHECK (quantity > 0),
    PRIMARY KEY (order_id, product_id)
);

CREATE TABLE reservation (
    order_id   UUID NOT NULL REFERENCES customer_order (id),
    product_id UUID NOT NULL,
    quantity   INT NOT NULL CHECK (quantity > 0),
    status     TEXT NOT NULL CHECK (status IN ('RESERVED', 'COMMITTED', 'RELEASED')),
    PRIMARY KEY (order_id, product_id)
);

-- One row per Idempotency-Key the shopper sent for an order. Card data is never stored.
CREATE TABLE payment_attempt (
    id                UUID PRIMARY KEY,
    order_id          UUID NOT NULL REFERENCES customer_order (id),
    client_key        TEXT NOT NULL,
    method            TEXT NOT NULL CHECK (method IN ('CARD', 'PIX')),
    amount_minor      BIGINT NOT NULL CHECK (amount_minor > 0),
    pix_expires_in    INT,
    vintem_payment_id UUID UNIQUE,
    status            TEXT NOT NULL CHECK (status IN ('SUBMITTED', 'AUTHORIZED', 'PIX_PENDING', 'SUCCEEDED',
                                                      'DECLINED', 'FAILED', 'VOIDED', 'EXPIRED', 'REFUNDED')),
    decline_reason    TEXT,
    pix_copy_paste    TEXT,
    pix_expires_at    TIMESTAMPTZ,
    checks            INT NOT NULL DEFAULT 0,
    -- When the reconciler should look at this attempt next; NULL when nothing is left to do.
    next_check_at     TIMESTAMPTZ,
    last_error        TEXT,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (order_id, client_key)
);

CREATE INDEX payment_attempt_due_idx ON payment_attempt (next_check_at) WHERE next_check_at IS NOT NULL;

-- Webhook event ids already applied; vintem redelivers with the same id.
CREATE TABLE webhook_event (
    id          UUID PRIMARY KEY,
    received_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
