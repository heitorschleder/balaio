package dev.balaio.shipping.courier;

import java.util.UUID;

public record Courier(UUID id, String name) {

    /** Request attribute holding the authenticated courier on {@code /courier/**}. */
    public static final String ATTRIBUTE = "dev.balaio.shipping.courier";
}
