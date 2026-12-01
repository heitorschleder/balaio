package dev.balaio.orders.invoice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

class OrderInvoicesApiTest extends InvoicingTestBase {

    @Autowired
    InvoiceIssuer issuer;

    private ResponseEntity<byte[]> xml(UUID orderId, UUID sellerId) {
        return api().get().uri("/orders/{o}/invoices/{s}/xml", orderId, sellerId).retrieve().toEntity(byte[].class);
    }

    private JsonNode problem(ResponseEntity<byte[]> response) throws Exception {
        return new com.fasterxml.jackson.databind.ObjectMapper().readTree(response.getBody());
    }

    @Test
    void confirmedOrderListsPendingThenAuthorized() {
        UUID seller = seller("SP");
        UUID order = placeOrder(CPF, "PR", new Item(seller, "moda", 8900, 1));
        TALAO.down(true);

        pay(order, "k1", card("4111111111111111"));

        JsonNode pending = getOrder(order).get("invoices");
        assertThat(pending).hasSize(1);
        assertThat(pending.get(0).get("sellerId").asText()).isEqualTo(seller.toString());
        assertThat(pending.get(0).get("sellerName").asText()).isEqualTo("Loja " + seller.toString().substring(0, 8) + " (sample)");
        assertThat(pending.get(0).get("status").asText()).isEqualTo("PENDING");
        assertThat(pending.get(0).has("number")).isFalse();

        TALAO.down(false);

        await().atMost(Duration.ofSeconds(30)).untilAsserted(
                () -> assertThat(getOrder(order).get("invoices").get(0).get("status").asText()).isEqualTo("AUTHORIZED"));
        JsonNode invoice = getOrder(order).get("invoices").get(0);
        assertThat(invoice.get("series").asInt()).isEqualTo(1);
        assertThat(invoice.get("number").asLong()).isEqualTo(1);
        assertThat(invoice.get("accessKey").asText()).matches("\\d{44}");
        assertThat(invoice.has("reason")).isFalse();
    }

    @Test
    void unconfirmedOrderHasNoInvoices() {
        UUID order = placeOrder(CPF, "PR", new Item(seller("SP"), "moda", 8900, 1));

        assertThat(getOrder(order).has("invoices")).isFalse();
    }

    @Test
    void skippedInvoiceShowsItsReasonAndHasNoXml() throws Exception {
        UUID seller = seller("SP");
        UUID order = placeOrder(null, "PR", new Item(seller, "moda", 8900, 1));
        confirmQuietly(order);
        issuer.issueFor(order);

        JsonNode invoice = getOrder(order).get("invoices").get(0);
        assertThat(invoice.get("status").asText()).isEqualTo("SKIPPED");
        assertThat(invoice.get("reason").asText()).isEqualTo("NO_TAX_ID");
        var response = xml(order, seller);
        assertThat(response.getStatusCode().value()).isEqualTo(404);
        assertThat(problem(response).get("type").asText()).endsWith("/invoice-not-found");
    }

    @Test
    void confirmedOrderWithoutCpfIsSkippedBeforeTheConsumerSeesIt() {
        // Like an order confirmed before invoicing was turned on: no event will ever reach the consumer.
        UUID seller = seller("SP");
        UUID order = placeOrder(null, "PR", new Item(seller, "moda", 8900, 1));
        confirmQuietly(order);

        JsonNode invoice = getOrder(order).get("invoices").get(0);
        assertThat(invoice.get("status").asText()).isEqualTo("SKIPPED");
        assertThat(invoice.get("reason").asText()).isEqualTo("NO_TAX_ID");
    }

    @Test
    void xmlIsServedForTheOrdersOwnInvoice() {
        UUID seller = seller("SP");
        UUID order = placeOrder(CPF, "PR", new Item(seller, "moda", 8900, 1));
        confirmQuietly(order);
        issuer.issueFor(order);

        var response = xml(order, seller);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getHeaders().getContentType().isCompatibleWith(MediaType.APPLICATION_XML)).isTrue();
        assertThat(new String(response.getBody(), StandardCharsets.UTF_8))
                .contains(getOrder(order).get("invoices").get(0).get("accessKey").asText());
    }

    @Test
    void xmlOfAnotherOrdersSellerIs404() throws Exception {
        UUID mine = seller("SP");
        UUID theirs = seller("MG");
        UUID myOrder = placeOrder(CPF, "PR", new Item(mine, "moda", 8900, 1));
        UUID theirOrder = placeOrder(CPF, "PR", new Item(theirs, "cafe", 4590, 1));
        confirmQuietly(myOrder);
        confirmQuietly(theirOrder);
        issuer.issueFor(myOrder);
        issuer.issueFor(theirOrder);

        var response = xml(myOrder, theirs);

        assertThat(response.getStatusCode().value()).isEqualTo(404);
        assertThat(problem(response).get("type").asText()).endsWith("/invoice-not-found");
        var unknownOrder = xml(UUID.randomUUID(), mine);
        assertThat(unknownOrder.getStatusCode().value()).isEqualTo(404);
        assertThat(problem(unknownOrder).get("type").asText()).endsWith("/not-found");
    }

    @Test
    void xmlWhileTalaoIsDownIs503() throws Exception {
        UUID seller = seller("SP");
        UUID order = placeOrder(CPF, "PR", new Item(seller, "moda", 8900, 1));
        confirmQuietly(order);
        issuer.issueFor(order);
        TALAO.down(true);

        var response = xml(order, seller);

        assertThat(response.getStatusCode().value()).isEqualTo(503);
        assertThat(problem(response).get("type").asText()).endsWith("/talao-unavailable");
        assertThat(response.getHeaders().getFirst("Retry-After")).isNotNull();
    }
}
