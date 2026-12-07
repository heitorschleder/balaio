-- Refunds made in Vintém reach the order (E3, ADR 0017).

-- A confirmed order whose payment was refunded in full. refunded_minor also records partial refunds, which
-- leave the order CONFIRMED.
ALTER TABLE customer_order DROP CONSTRAINT customer_order_status_check;
ALTER TABLE customer_order ADD CONSTRAINT customer_order_status_check
    CHECK (status IN ('AWAITING_PAYMENT', 'PAYMENT_PENDING', 'CONFIRMED', 'CANCELLED', 'REFUNDED'));
ALTER TABLE customer_order ADD COLUMN refunded_minor BIGINT NOT NULL DEFAULT 0 CHECK (refunded_minor >= 0);

-- When the reconciler next reads a confirmed order's payment to find refunds made without a webhook reaching
-- Balaio. NULL when it is no longer watched (refunded in full, or paid more than 30 days ago).
ALTER TABLE customer_order ADD COLUMN refund_check_at TIMESTAMPTZ;
CREATE INDEX customer_order_refund_check_idx ON customer_order (refund_check_at) WHERE refund_check_at IS NOT NULL;
UPDATE customer_order o SET refund_check_at = now()
FROM payment_attempt a
WHERE a.id = o.current_attempt_id AND o.status = 'CONFIRMED' AND a.status IN ('SUCCEEDED', 'REFUNDED')
  AND a.created_at > now() - interval '30 days';

-- Invoices of a refunded order: cancelled in Talão, or past Talão's 24-hour window and needing a return invoice.
ALTER TABLE order_invoice DROP CONSTRAINT order_invoice_status_check;
ALTER TABLE order_invoice ADD CONSTRAINT order_invoice_status_check
    CHECK (status IN ('AUTHORIZED', 'REJECTED', 'FAILED', 'SKIPPED', 'CANCELLED', 'RETURN_REQUIRED'));

-- Units of a refunded order's package that never left the seller, back on sale.
ALTER TABLE stock_movement DROP CONSTRAINT stock_movement_kind_check;
ALTER TABLE stock_movement ADD CONSTRAINT stock_movement_kind_check
    CHECK (kind IN ('SET', 'ADJUSTED', 'RESERVED', 'RELEASED', 'SOLD', 'RETURNED'));
