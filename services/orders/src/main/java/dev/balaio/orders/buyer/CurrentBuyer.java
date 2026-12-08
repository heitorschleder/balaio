package dev.balaio.orders.buyer;

import java.util.UUID;

/** The signed-in buyer of a request, set by {@link BuyerAuthInterceptor}. */
public record CurrentBuyer(UUID buyerId, UUID sessionId) {

    public static final String ATTRIBUTE = "balaio.currentBuyer";
}
