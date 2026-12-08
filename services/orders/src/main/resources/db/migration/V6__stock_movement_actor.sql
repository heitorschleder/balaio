-- Who changed the stock by hand: a Balaio operator (admin API) or the product's seller (seller API).
-- Null for movements an order made (reserved, released, sold, returned).
ALTER TABLE stock_movement ADD COLUMN actor TEXT CHECK (actor IN ('OPERATOR', 'SELLER'));
