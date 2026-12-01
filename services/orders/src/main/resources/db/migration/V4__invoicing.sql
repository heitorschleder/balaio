-- Invoices from Talão (M11, ADR 0016). The buyer's CPF goes on the invoice; it is optional at checkout,
-- so orders without one (and every order placed before M11) have NULL and get no invoice.
ALTER TABLE customer_order ADD COLUMN buyer_tax_id TEXT CHECK (buyer_tax_id ~ '^\d{11}$');

-- The product's catalog category at checkout; it picks the NCM. NULL for lines placed before M11.
ALTER TABLE order_line ADD COLUMN category_slug TEXT;

-- What a seller needs to issue invoices through Talão. Kept here for now; a seller settings page is future
-- work. talao_issuer_id is filled the first time the seller issues (Talão answers 409 to a second
-- registration of the same CNPJ, and the issuer is found again by CNPJ).
CREATE TABLE seller_fiscal_profile (
    seller_id          UUID PRIMARY KEY,
    cnpj               TEXT NOT NULL CHECK (cnpj ~ '^\d{14}$'),
    legal_name         TEXT NOT NULL,
    state_registration TEXT NOT NULL,
    uf                 CHAR(2) NOT NULL,
    regime             TEXT NOT NULL CHECK (regime IN ('SIMPLES_NACIONAL', 'LUCRO_REAL')),
    talao_issuer_id    UUID
);

-- One invoice per order and seller package. A row is final: it is never issued again. SKIPPED and FAILED
-- carry a reason and no Talão invoice.
CREATE TABLE order_invoice (
    order_id         UUID NOT NULL REFERENCES customer_order (id),
    seller_id        UUID NOT NULL,
    status           TEXT NOT NULL CHECK (status IN ('AUTHORIZED', 'REJECTED', 'FAILED', 'SKIPPED')),
    talao_invoice_id UUID,
    series           INT,
    number           BIGINT,
    access_key       TEXT,
    reason           TEXT,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (order_id, seller_id)
);
