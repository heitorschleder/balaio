package dev.balaio.orders.invoice;

import java.util.Map;

/**
 * The NCM (Mercosur goods code) for a catalog category. A sandbox simplification: a real NCM belongs to each
 * product, but the catalog has none, so every product of a category shares one representative code.
 */
final class Ncm {

    private static final Map<String, String> BY_CATEGORY = Map.of(
            "cafe", "09012100",        // roasted coffee, not decaffeinated
            "casa", "63049300",        // furnishing articles of synthetic fibres
            "cozinha", "73239900",     // other iron or steel household articles
            "eletronicos", "85176299", // other apparatus for transmitting or receiving data
            "esporte", "95069100",     // articles for physical exercise
            "ferramentas", "82055900", // other hand tools
            "moda", "61091000",        // cotton T-shirts
            "papelaria", "48201000");  // notebooks, diaries and similar

    private Ncm() {}

    /** Null for an unknown category or a line without one (placed before M11). */
    static String forCategory(String slug) {
        return slug == null ? null : BY_CATEGORY.get(slug);
    }
}
