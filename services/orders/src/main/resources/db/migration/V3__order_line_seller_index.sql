-- A seller's orders (GET /seller/orders, M7) are found through their lines.
CREATE INDEX order_line_seller_idx ON order_line (seller_id, order_id);
