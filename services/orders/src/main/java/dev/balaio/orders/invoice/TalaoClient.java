package dev.balaio.orders.invoice;

import com.fasterxml.jackson.databind.JsonNode;
import dev.balaio.orders.OrdersProperties;
import java.io.IOException;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Talão's issuer and invoice API. Every failure is one of two kinds: {@link TalaoUnavailableException}
 * (network, 5xx, or a 4xx that is not one of Talão's problems; retry later) or {@link TalaoRefusedException}
 * (a 4xx problem from Talão; the request itself is wrong).
 */
@Component
@ConditionalOnInvoicing
class TalaoClient {

    record IssueRequest(UUID issuerId, int series, Recipient recipient, List<Item> items) {}

    /** @param taxId CPF digits; @param uf the delivery state */
    record Recipient(String taxId, String name, String uf) {}

    record Item(String sku, String description, String ncm, String cfop, long quantity, long unitPriceCents,
            long discountCents) {}

    /**
     * @param status {@code AUTHORIZED} or {@code REJECTED} for a new invoice; a replay can also return
     *        {@code CANCELLED} (cancelled in Talão since). {@code rejection} only for REJECTED
     */
    record TalaoInvoice(UUID id, String status, int series, long number, String accessKey, Rejection rejection) {}

    record Rejection(int code, String reason) {}

    private record Issuer(UUID id) {}

    /** Every problem Talão answers has a {@code type} under this prefix. */
    private static final String PROBLEM_TYPES = "https://talao.dev/problems/";

    private final RestClient http;

    TalaoClient(OrdersProperties properties) {
        var factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build());
        factory.setReadTimeout(Duration.ofSeconds(5));
        this.http = RestClient.builder().baseUrl(properties.talao().url()).requestFactory(factory).build();
    }

    /**
     * Registers the seller as an issuer and returns its id. Talão answers 409 when the CNPJ is already there
     * (registered before the id was stored here, or this database was reset): the issuer is then looked up.
     */
    UUID registerIssuer(FiscalProfile profile) {
        var body = Map.of("cnpj", profile.cnpj(), "legalName", profile.legalName(),
                "stateRegistration", profile.stateRegistration(), "uf", profile.uf(), "regime", profile.regime());
        Issuer created = call(() -> http.post().uri("/issuers").contentType(MediaType.APPLICATION_JSON).body(body)
                .exchange((request, response) -> {
                    if (response.getStatusCode().value() == HttpStatus.CONFLICT.value()) {
                        return null;
                    }
                    return read(response, Issuer.class);
                }));
        if (created != null) {
            return created.id();
        }
        Issuer existing = call(() -> http.get().uri("/issuers?cnpj={cnpj}", profile.cnpj())
                .exchange((request, response) -> {
                    if (response.getStatusCode().value() == HttpStatus.NOT_FOUND.value()) {
                        // Only if the issuer vanished between the 409 and this read.
                        throw new TalaoUnavailableException("Talão reported CNPJ " + profile.cnpj()
                                + " as registered but does not find it");
                    }
                    return read(response, Issuer.class);
                }));
        return existing.id();
    }

    /** 201 and 200 (a replay of {@code idempotencyKey} for this issuer) both return the invoice. */
    TalaoInvoice issue(UUID issuerId, String idempotencyKey, IssueRequest request) {
        return call(() -> http.post().uri("/invoices").header("Idempotency-Key", idempotencyKey)
                .contentType(MediaType.APPLICATION_JSON).body(request)
                .exchange((req, response) -> read(response, TalaoInvoice.class)));
    }

    /** Cancels an authorized invoice; Talão refuses once 24 hours have passed or when it is not AUTHORIZED. */
    TalaoInvoice cancel(UUID invoiceId, String reason) {
        return call(() -> http.post().uri("/invoices/{id}/cancellation", invoiceId).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("reason", reason)).exchange((request, response) -> read(response, TalaoInvoice.class)));
    }

    TalaoInvoice get(UUID invoiceId) {
        return call(() -> http.get().uri("/invoices/{id}", invoiceId)
                .exchange((request, response) -> read(response, TalaoInvoice.class)));
    }

    byte[] xml(UUID invoiceId) {
        return call(() -> http.get().uri("/invoices/{id}/xml", invoiceId).accept(MediaType.APPLICATION_XML)
                .exchange((request, response) -> read(response, byte[].class)));
    }

    private interface Call<T> {
        T run();
    }

    private static <T> T call(Call<T> call) {
        try {
            return call.run();
        } catch (RestClientException e) {
            throw new TalaoUnavailableException("Talão did not answer: " + e.getMessage(), e);
        }
    }

    private static <T> T read(RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse response, Class<T> type)
            throws IOException {
        int status = response.getStatusCode().value();
        if (response.getStatusCode().is2xxSuccessful()) {
            T body = response.bodyTo(type);
            if (body == null) {
                throw new TalaoUnavailableException("Talão answered " + status + " without a body");
            }
            return body;
        }
        if (response.getStatusCode().is4xxClientError()) {
            JsonNode problem = problem(response);
            if (problem != null && problem.path("type").asText("").startsWith(PROBLEM_TYPES)) {
                String detail = problem.hasNonNull("detail") ? problem.get("detail").asText() : "HTTP " + status;
                throw new TalaoRefusedException(status, problem.path("type").asText().substring(PROBLEM_TYPES.length()),
                        detail);
            }
            // Not Talão's own refusal: most likely TALAO_URL points at something else. Nothing is wrong
            // with the request, so it is retried until the URL is fixed rather than stored as FAILED.
            throw new TalaoUnavailableException("Talão answered " + status + " without a Talão problem");
        }
        throw new TalaoUnavailableException("Talão answered " + status);
    }

    /** The body as JSON, or null when it is not JSON. */
    private static JsonNode problem(RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse response) {
        try {
            return response.bodyTo(JsonNode.class);
        } catch (RestClientException e) {
            return null;
        }
    }
}
