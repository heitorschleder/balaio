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
