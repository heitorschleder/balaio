-- Invoices from Talão (M11, ADR 0016). The buyer's CPF goes on the invoice; it is optional at checkout,
-- so orders without one (and every order placed before M11) have NULL and get no invoice.
ALTER TABLE customer_order ADD COLUMN buyer_tax_id TEXT CHECK (buyer_tax_id ~ '^\d{11}$');

-- The product's catalog category at checkout; it picks the NCM. NULL for lines placed before M11.
ALTER TABLE order_line ADD COLUMN category_slug TEXT;
