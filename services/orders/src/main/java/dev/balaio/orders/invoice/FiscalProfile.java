package dev.balaio.orders.invoice;

import java.util.UUID;

/**
 * A seller's data as an invoice issuer. {@code cnpj} is 14 digits, {@code uf} the seller's state, {@code regime}
 * {@code SIMPLES_NACIONAL} or {@code LUCRO_REAL}; {@code talaoIssuerId} is null until the seller first issues.
 */
record FiscalProfile(UUID sellerId, String cnpj, String legalName, String stateRegistration, String uf, String regime,
        UUID talaoIssuerId) {}
