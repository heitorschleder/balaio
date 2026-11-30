package dev.balaio.shipping.shipment;

/** Why a delivery attempt failed, as the courier reports it. */
public enum FailureReason {
    RECIPIENT_ABSENT, ADDRESS_NOT_FOUND, REFUSED, DAMAGED
}
