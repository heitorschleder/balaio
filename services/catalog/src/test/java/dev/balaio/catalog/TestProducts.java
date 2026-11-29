package dev.balaio.catalog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;

/** Seller-API helpers for tests. */
public final class TestProducts {

    private static final ObjectMapper JSON = new ObjectMapper();

    private TestProducts() {}

    public static ObjectNode body(String sku, String title, String category, long priceMinor, String status) {
        ObjectNode node = JSON.createObjectNode()
                .put("sku", sku)
                .put("title", title)
                .put("description", "")
                .put("categorySlug", category)
                .put("priceMinor", priceMinor)
                .put("currency", "BRL");
        if (status != null) {
            node.put("status", status);
        }
        return node;
    }

    public static ResponseEntity<JsonNode> post(RestClient api, TestSellers.Created seller, JsonNode body) {
        return api.post().uri("/seller/products").header("Authorization", seller.bearer())
                .contentType(MediaType.APPLICATION_JSON).body(body.toString())
                .retrieve().toEntity(JsonNode.class);
    }

    public static ResponseEntity<JsonNode> put(RestClient api, TestSellers.Created seller, UUID id, String ifMatch, JsonNode body) {
        var request = api.put().uri("/seller/products/{id}", id).header("Authorization", seller.bearer())
                .contentType(MediaType.APPLICATION_JSON).body(body.toString());
        if (ifMatch != null) {
            request.header("If-Match", ifMatch);
        }
        return request.retrieve().toEntity(JsonNode.class);
    }

    /** Creates a product and returns its id; fails the test on anything but 201. */
    public static UUID create(RestClient api, TestSellers.Created seller, JsonNode body) {
        var response = post(api, seller, body);
        if (response.getStatusCode() != HttpStatus.CREATED) {
            throw new IllegalStateException("product not created: " + response);
        }
        return UUID.fromString(response.getBody().get("id").asText());
    }
}
