-- A refunded order (E3, ADR 0017): packages not picked up yet are cancelled; packages already picked up or
-- delivered keep their status and are flagged to go back to the seller.
ALTER TABLE shipment DROP CONSTRAINT shipment_status_check;
ALTER TABLE shipment ADD CONSTRAINT shipment_status_check
    CHECK (status IN ('READY_FOR_PICKUP', 'ASSIGNED', 'PICKED_UP', 'DELIVERED', 'DELIVERY_FAILED', 'CANCELLED'));
ALTER TABLE shipment ADD COLUMN return_to_seller BOOLEAN NOT NULL DEFAULT false;
