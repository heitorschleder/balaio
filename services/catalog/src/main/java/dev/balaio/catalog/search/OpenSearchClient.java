package dev.balaio.catalog.search;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

/**
 * The few OpenSearch REST calls the catalog needs, as plain JSON over HTTP. I/O errors, 5xx and a
 * missing index become {@link SearchUnavailableException}; any other 4xx is a bug on our side.
 */
public class OpenSearchClient {

    /** Ids that failed in a bulk request, with OpenSearch's reason. Empty means every document landed. */
    public record BulkOutcome(Map<UUID, String> failures) {}

    private static final MediaType NDJSON = new MediaType("application", "x-ndjson", StandardCharsets.UTF_8);

    private final RestClient http;
    private final ObjectMapper json;

    public OpenSearchClient(String baseUrl, ObjectMapper json) {
        var requestFactory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build());
        requestFactory.setReadTimeout(Duration.ofSeconds(5));
        this.http = RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory).build();
        this.json = json;
    }

    public boolean aliasExists(String alias) {
        return call(() -> {
            try {
                http.head().uri("/_alias/{alias}", alias).retrieve().toBodilessEntity();
                return true;
            } catch (HttpClientErrorException.NotFound e) {
                return false;
            }
        });
    }

    /** Creates {@code index} with {@code alias}; an index that already exists (another instance won) is fine. */
    public void createIndex(String index, String alias, String definitionJson) {
        call(() -> {
            try {
                ObjectNode body = (ObjectNode) json.readTree(definitionJson);
                body.putObject("aliases").putObject(alias);
                http.put().uri("/{index}", index).contentType(MediaType.APPLICATION_JSON).body(body.toString())
                        .retrieve().toBodilessEntity();
            } catch (HttpClientErrorException.BadRequest e) {
                if (!e.getResponseBodyAsString().contains("resource_already_exists_exception")) {
                    throw e;
                }
            } catch (JsonProcessingException e) {
                throw new IllegalStateException("index definition is not valid JSON", e);
            }
            return null;
        });
    }

    /**
     * Indexes each document with external versioning. A version conflict means the index already holds
     * this or a newer version of the product, which is success. {@code require_alias} stops OpenSearch
     * from auto-creating an unmapped index when the alias is missing.
     */
    public BulkOutcome bulkIndex(String alias, List<ProductDocument> documents) {
        var body = new StringBuilder();
        try {
            for (ProductDocument doc : documents) {
                body.append("{\"index\":{\"_id\":\"").append(doc.id())
                        .append("\",\"version\":").append(doc.version())
                        .append(",\"version_type\":\"external\"}}\n")
                        .append(json.writeValueAsString(doc)).append('\n');
            }
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("product document could not be serialized", e);
        }
        JsonNode response = call(() -> http.post().uri("/{alias}/_bulk?require_alias=true", alias)
                .contentType(NDJSON).body(body.toString()).retrieve().body(JsonNode.class));
        Map<UUID, String> failures = new LinkedHashMap<>();
        for (JsonNode item : response.get("items")) {
            JsonNode result = item.get("index");
            int status = result.get("status").asInt();
            if (status >= 300 && status != HttpStatus.CONFLICT.value()) {
                JsonNode error = result.path("error");
                String reason = status + " " + error.path("type").asText() + ": " + error.path("reason").asText();
                if (error.has("caused_by")) {
                    reason += " (" + error.at("/caused_by/reason").asText() + ")";
                }
                failures.put(UUID.fromString(result.get("_id").asText()), reason);
            }
        }
        return new BulkOutcome(failures);
    }

    /** A missing index (dropped, or not created yet) is an outage too: the indexer recreates it. */
    public JsonNode search(String alias, JsonNode query) {
        return call(() -> {
            try {
                return http.post().uri("/{alias}/_search", alias).contentType(MediaType.APPLICATION_JSON)
                        .body(query.toString()).retrieve().body(JsonNode.class);
            } catch (HttpClientErrorException.NotFound e) {
                throw new SearchUnavailableException("search index " + alias + " does not exist yet", e);
            }
        });
    }

    private static <T> T call(Supplier<T> request) {
        try {
            return request.get();
        } catch (ResourceAccessException e) {
            throw new SearchUnavailableException("search is unavailable: " + e.getMessage(), e);
        } catch (HttpServerErrorException e) {
            throw new SearchUnavailableException("search is unavailable: OpenSearch answered " + e.getStatusCode(), e);
        }
    }
}
