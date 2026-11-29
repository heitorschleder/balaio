package dev.balaio.catalog.search;

import dev.balaio.catalog.error.CatalogException;

/** Validated search parameters. Without {@code q}, results default to newest first. */
public record SearchQuery(
        String text,
        String category,
        String seller,
        Long minPrice,
        Long maxPrice,
        Sort sort,
        int page,
        int size) {

    public enum Sort { RELEVANCE, PRICE_ASC, PRICE_DESC, NEWEST }

    static final int MAX_SIZE = 50;
    /** Deep offset paging gets slow and is never what a shopper does; refine the query instead. */
    static final int MAX_WINDOW = 1000;
    static final int MAX_TEXT = 200;

    public static SearchQuery of(String q, String category, String seller, Long minPrice, Long maxPrice,
                                 String sort, int page, int size) {
        String text = q == null || q.isBlank() ? null : q.trim();
        if (text != null && text.length() > MAX_TEXT) {
            throw CatalogException.validation("q must be at most " + MAX_TEXT + " characters");
        }
        if (size < 1 || size > MAX_SIZE) {
            throw CatalogException.validation("size must be between 1 and " + MAX_SIZE);
        }
        if (page < 1 || (long) page * size > MAX_WINDOW) {
            throw CatalogException.validation("page must be at least 1 and page × size at most " + MAX_WINDOW
                    + "; narrow the search instead of paging further");
        }
        if ((minPrice != null && minPrice < 0) || (maxPrice != null && maxPrice < 0)) {
            throw CatalogException.validation("minPrice and maxPrice must not be negative");
        }
        if (minPrice != null && maxPrice != null && minPrice > maxPrice) {
            throw CatalogException.validation("minPrice must not be greater than maxPrice");
        }
        return new SearchQuery(text, blankToNull(category), blankToNull(seller), minPrice, maxPrice,
                parseSort(sort, text != null), page, size);
    }

    private static Sort parseSort(String sort, boolean hasText) {
        if (sort == null || sort.isBlank()) {
            return hasText ? Sort.RELEVANCE : Sort.NEWEST;
        }
        return switch (sort) {
            case "relevance" -> Sort.RELEVANCE;
            case "price_asc" -> Sort.PRICE_ASC;
            case "price_desc" -> Sort.PRICE_DESC;
            case "newest" -> Sort.NEWEST;
            default -> throw CatalogException.validation("sort must be relevance, price_asc, price_desc or newest");
        };
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
