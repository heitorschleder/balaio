package dev.balaio.catalog.search;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.balaio.catalog.product.Category;
import dev.balaio.catalog.product.ProductImage;
import dev.balaio.catalog.product.ProductImageRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Builds the OpenSearch query. Category and seller filters go in {@code post_filter} so each facet
 * can count with every filter except its own: picking "Cozinha" still shows how many hits the
 * other categories have.
 */
@Service
public class SearchService {

    private static final int CATEGORY_FACET_SIZE = 20;
    private static final int SELLER_FACET_SIZE = 10;

    private final OpenSearchClient client;
    private final ObjectMapper json;
    private final ProductImageRepository images;

    public SearchService(OpenSearchClient client, ObjectMapper json, ProductImageRepository images) {
        this.client = client;
        this.json = json;
        this.images = images;
    }

    public SearchResult search(SearchQuery query) {
        JsonNode response = client.search(SearchIndex.ALIAS, build(query));
        return new SearchResult(
                withImages(items(response.at("/hits/hits"))),
                response.at("/hits/total/value").asLong(),
                query.page(),
                query.size(),
                new SearchResult.Facets(
                        facet(response.at("/aggregations/categories/values/buckets")),
                        facet(response.at("/aggregations/sellers/values/buckets"))));
    }

    ObjectNode build(SearchQuery query) {
        ObjectNode body = json.createObjectNode()
                .put("from", (query.page() - 1) * query.size())
                .put("size", query.size())
                .put("track_total_hits", true);

        ObjectNode bool = body.putObject("query").putObject("bool");
        ArrayNode filter = bool.putArray("filter");
        filter.add(term("status", "ACTIVE"));
        if (query.minPrice() != null || query.maxPrice() != null) {
            ObjectNode range = filter.addObject().putObject("range").putObject("priceMinor");
            if (query.minPrice() != null) {
                range.put("gte", query.minPrice());
            }
            if (query.maxPrice() != null) {
                range.put("lte", query.maxPrice());
            }
        }
        if (query.text() != null) {
            ObjectNode match = bool.putArray("must").addObject().putObject("multi_match");
            match.put("query", query.text())
                    .put("fuzziness", "AUTO")
                    .put("operator", "and")
                    .putArray("fields").add("title^3").add("description").add("categoryName").add("sellerName");
        }

        JsonNode categoryFilter = query.category() == null ? null : term("categorySlug", query.category());
        JsonNode sellerFilter = query.seller() == null ? null : term("sellerSlug", query.seller());
        ArrayNode postFilter = json.createArrayNode();
        if (categoryFilter != null) {
            postFilter.add(categoryFilter);
        }
        if (sellerFilter != null) {
            postFilter.add(sellerFilter);
        }
        if (!postFilter.isEmpty()) {
            body.putObject("post_filter").putObject("bool").set("filter", postFilter);
        }

        ObjectNode aggs = body.putObject("aggs");
        aggs.set("categories", facetAgg(sellerFilter, "categorySlug", "categoryName.raw", CATEGORY_FACET_SIZE));
        aggs.set("sellers", facetAgg(categoryFilter, "sellerSlug", "sellerName.raw", SELLER_FACET_SIZE));

        ArrayNode sort = body.putArray("sort");
        switch (query.sort()) {
            case RELEVANCE -> sort.add("_score").add(field("createdAt", "desc"));
            case PRICE_ASC -> sort.add(field("priceMinor", "asc"));
            case PRICE_DESC -> sort.add(field("priceMinor", "desc"));
            case NEWEST -> sort.add(field("createdAt", "desc"));
        }
        sort.add(field("id", "asc")); // stable order across pages when everything else ties
        return body;
    }

    private ObjectNode facetAgg(JsonNode otherFilter, String keyField, String nameField, int size) {
        ObjectNode agg = json.createObjectNode();
        if (otherFilter == null) {
            agg.putObject("filter").putObject("match_all");
        } else {
            agg.set("filter", otherFilter);
        }
        ObjectNode values = agg.putObject("aggs").putObject("values");
        values.putObject("terms").put("field", keyField).put("size", size);
        values.putObject("aggs").putObject("name").putObject("terms").put("field", nameField).put("size", 1);
        return agg;
    }

    private ObjectNode term(String field, String value) {
        ObjectNode term = json.createObjectNode();
        term.putObject("term").put(field, value);
        return term;
    }

    private ObjectNode field(String field, String order) {
        return json.createObjectNode().put(field, order);
    }

    /** Photos come from Postgres, not the index, so a new or changed photo needs no reindex. */
    private List<SearchResult.Item> withImages(List<SearchResult.Item> items) {
        Map<UUID, ProductImage> first = images.firstImages(items.stream().map(SearchResult.Item::id).toList());
        return items.stream().map(item -> item.withImage(first.get(item.id()))).toList();
    }

    private static List<SearchResult.Item> items(JsonNode hits) {
        List<SearchResult.Item> items = new ArrayList<>();
        for (JsonNode hit : hits) {
            JsonNode doc = hit.get("_source");
            items.add(new SearchResult.Item(
                    UUID.fromString(doc.get("id").asText()),
                    doc.get("title").asText(),
                    doc.get("priceMinor").asLong(),
                    doc.get("currency").asText(),
                    new Category(doc.get("categorySlug").asText(), doc.get("categoryName").asText()),
                    new SearchResult.Seller(UUID.fromString(doc.get("sellerId").asText()),
                            doc.get("sellerSlug").asText(), doc.get("sellerName").asText()),
                    null));
        }
        return items;
    }

    private static List<SearchResult.FacetValue> facet(JsonNode buckets) {
        List<SearchResult.FacetValue> values = new ArrayList<>();
        for (JsonNode bucket : buckets) {
            values.add(new SearchResult.FacetValue(
                    bucket.get("key").asText(),
                    bucket.at("/name/buckets/0/key").asText(),
                    bucket.get("doc_count").asLong()));
        }
        return values;
    }
}
