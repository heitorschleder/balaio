-- Buyer accounts (ADR 0019). Email is stored trimmed and lower-cased; the password as a BCrypt hash.
CREATE TABLE buyer_account (
    id            UUID PRIMARY KEY,
    email         TEXT NOT NULL UNIQUE,
    name          TEXT NOT NULL,
    password_hash TEXT NOT NULL,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- A signed-in browser. Both tokens are kept as sha256: the session token for the web app, and the
-- read-only support pass the storefront hands to Prosa's widget. Signing out deletes the row.
CREATE TABLE buyer_session (
    id                UUID PRIMARY KEY,
    buyer_id          UUID NOT NULL REFERENCES buyer_account (id),
    token_hash        BYTEA NOT NULL UNIQUE,
    support_pass_hash BYTEA NOT NULL UNIQUE,
    expires_at        TIMESTAMPTZ NOT NULL,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX buyer_session_buyer ON buyer_session (buyer_id);

-- Failed sign-ins per email typed (sha256 of the normalized email), whether or not an account has it.
CREATE TABLE buyer_sign_in_throttle (
    email_hash     BYTEA PRIMARY KEY,
    failures       INT NOT NULL,
    locked_until   TIMESTAMPTZ,
    last_failed_at TIMESTAMPTZ NOT NULL
);

-- Orders placed while signed in. Guest orders keep it null.
ALTER TABLE customer_order ADD COLUMN buyer_id UUID REFERENCES buyer_account (id);
CREATE INDEX customer_order_buyer ON customer_order (buyer_id, created_at DESC) WHERE buyer_id IS NOT NULL;
