package dev.balaio.catalog.search;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Product search for shoppers. Eventually consistent with writes (ADR 0003). */
@RestController
public class SearchController {

    private final SearchService search;

    public SearchController(SearchService search) {
        this.search = search;
    }

    @GetMapping("/search")
    SearchResult search(@RequestParam(required = false) String q,
                        @RequestParam(required = false) String category,
                        @RequestParam(required = false) String seller,
                        @RequestParam(required = false) Long minPrice,
                        @RequestParam(required = false) Long maxPrice,
                        @RequestParam(required = false) String sort,
                        @RequestParam(defaultValue = "1") int page,
                        @RequestParam(defaultValue = "20") int size) {
        return search.search(SearchQuery.of(q, category, seller, minPrice, maxPrice, sort, page, size));
    }
}
