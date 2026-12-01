package dev.balaio.orders.invoice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.fasterxml.jackson.databind.JsonNode;
import dev.balaio.orders.order.OrderEvents;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class InvoiceIssuingTest extends InvoicingTestBase {

    @Autowired
    InvoiceIssuer issuer;

    private static JsonNode firstItem(FakeTalao.Invoice invoice) {
        return invoice.request().get("items").get(0);
    }

    @Test
    void confirmedOrderGetsOneAuthorizedInvoicePerSeller() {
        UUID mg = seller("MG");
        UUID sp = seller("SP");
        UUID order = placeOrder(CPF, "PR", new Item(mg, "cafe", 4590, 2), new Item(sp, "moda", 8900, 1));
        confirmQuietly(order);

        issuer.issueFor(order);

        assertThat(invoices(order)).hasSize(2).allSatisfy(invoice -> {
            assertThat(invoice.status()).isEqualTo(InvoiceStatus.AUTHORIZED);
            assertThat(invoice.series()).isEqualTo(1);
            assertThat(invoice.number()).isEqualTo(1L);
            assertThat(invoice.accessKey()).matches("\\d{44}");
            assertThat(invoice.reason()).isNull();
        });
        FakeTalao.Invoice coffee = TALAO.invoice(invoice(order, mg).talaoInvoiceId());
        assertThat(coffee.issuerId()).isEqualTo(TALAO.issuerId(cnpj(mg)));
        assertThat(coffee.key()).isEqualTo(order.toString());
        JsonNode request = coffee.request();
        assertThat(request.get("series").asInt()).isEqualTo(1);
        assertThat(request.get("recipient").get("taxId").asText()).isEqualTo("52998224725");
        assertThat(request.get("recipient").get("name").asText()).isEqualTo("Ana Lima");
        assertThat(request.get("recipient").get("uf").asText()).isEqualTo("PR");
        assertThat(request.get("items")).hasSize(1);
        assertThat(firstItem(coffee).get("ncm").asText()).isEqualTo("09012100");
        assertThat(firstItem(coffee).get("quantity").asLong()).isEqualTo(2);
        assertThat(firstItem(coffee).get("unitPriceCents").asLong()).isEqualTo(4590);
        assertThat(firstItem(coffee).get("discountCents").asLong()).isZero();
        assertThat(firstItem(coffee).get("description").asText()).isEqualTo("Produto cafe");
        assertThat(firstItem(TALAO.invoice(invoice(order, sp).talaoInvoiceId())).get("ncm").asText()).isEqualTo("61091000");
        // The issuer is kept: the seller's next sale goes straight to issuing.
        assertThat(jdbc.sql("SELECT talao_issuer_id FROM seller_fiscal_profile WHERE seller_id = :s").param("s", mg)
                .query(UUID.class).single()).isEqualTo(coffee.issuerId());
    }

    @Test
    void cfopIs5102InsideTheSellersStateAnd6102Outside() {
        UUID local = seller("PR");
        UUID remote = seller("MG");
        UUID order = placeOrder(CPF, "PR", new Item(local, "casa", 3000, 1), new Item(remote, "casa", 3000, 1));
        confirmQuietly(order);

        issuer.issueFor(order);

        assertThat(firstItem(TALAO.invoice(invoice(order, local).talaoInvoiceId())).get("cfop").asText()).isEqualTo("5102");
        assertThat(firstItem(TALAO.invoice(invoice(order, remote).talaoInvoiceId())).get("cfop").asText()).isEqualTo("6102");
    }

    @Test
    void redeliveryIssuesNothingNew() {
        UUID order = placeOrder(CPF, "PR", new Item(seller("MG"), "cafe", 4590, 1), new Item(seller("SP"), "moda", 8900, 1));
        confirmQuietly(order);

        issuer.issueFor(order);
        issuer.issueFor(order);

        assertThat(TALAO.creations(order.toString())).isEqualTo(2);
        assertThat(invoices(order)).hasSize(2);
    }

    @Test
    void crashAfterTalaoAnsweredReplaysTheSameInvoice() {
        UUID seller = seller("MG");
        UUID order = placeOrder(CPF, "PR", new Item(seller, "cafe", 4590, 1));
        confirmQuietly(order);
        issuer.issueFor(order);
        StoredInvoice first = invoice(order, seller);
        // As if the consumer died after Talão answered and before the row was stored.
        jdbc.sql("DELETE FROM order_invoice WHERE order_id = :o").param("o", order).update();

        issuer.issueFor(order);

        assertThat(invoice(order, seller)).isEqualTo(first);
        assertThat(TALAO.creations(order.toString())).isEqualTo(1);
    }

    @Test
    void talaoDownThenUpStillIssues() {
        UUID seller = seller("MG");
        UUID order = placeOrder(CPF, "PR", new Item(seller, "cafe", 4590, 1));
        confirmQuietly(order);
        TALAO.down(true);

        assertThatThrownBy(() -> issuer.issueFor(order)).isInstanceOf(TalaoUnavailableException.class);
        assertThat(invoices(order)).isEmpty();

        TALAO.down(false);
        issuer.issueFor(order);
        assertThat(invoice(order, seller).status()).isEqualTo(InvoiceStatus.AUTHORIZED);
    }

    @Test
    void issuerAlreadyInTalaoIsFoundByCnpj() {
        UUID seller = seller("MG");
        UUID existing = TALAO.addIssuer(cnpj(seller));
        int registrations = TALAO.issuerRegistrations();
        UUID order = placeOrder(CPF, "PR", new Item(seller, "cafe", 4590, 1));
        confirmQuietly(order);

        issuer.issueFor(order);

        assertThat(TALAO.invoice(invoice(order, seller).talaoInvoiceId()).issuerId()).isEqualTo(existing);
        assertThat(TALAO.issuerRegistrations()).isEqualTo(registrations);
        assertThat(jdbc.sql("SELECT talao_issuer_id FROM seller_fiscal_profile WHERE seller_id = :s").param("s", seller)
                .query(UUID.class).single()).isEqualTo(existing);
    }

    @Test
    void issuerGoneFromTalaoIsRegisteredAgain() {
        UUID seller = seller("MG");
        UUID first = placeOrder(CPF, "PR", new Item(seller, "cafe", 4590, 1));
        confirmQuietly(first);
        issuer.issueFor(first);
        UUID staleIssuer = TALAO.issuerId(cnpj(seller));
        TALAO.forgetIssuer(cnpj(seller));
        UUID second = placeOrder(CPF, "PR", new Item(seller, "cafe", 4590, 1));
        confirmQuietly(second);

        issuer.issueFor(second);

        assertThat(invoice(second, seller).status()).isEqualTo(InvoiceStatus.AUTHORIZED);
        UUID newIssuer = TALAO.issuerId(cnpj(seller));
        assertThat(newIssuer).isNotNull().isNotEqualTo(staleIssuer);
        assertThat(jdbc.sql("SELECT talao_issuer_id FROM seller_fiscal_profile WHERE seller_id = :s").param("s", seller)
                .query(UUID.class).single()).isEqualTo(newIssuer);
    }

    @Test
    void orderWithoutCpfIsSkipped() {
        UUID seller = seller("MG");
        UUID order = placeOrder(null, "PR", new Item(seller, "cafe", 4590, 1));
        confirmQuietly(order);

        issuer.issueFor(order);

        assertThat(invoice(order, seller)).isEqualTo(
                new StoredInvoice(order, seller, InvoiceStatus.SKIPPED, null, null, null, null, "NO_TAX_ID"));
        assertThat(TALAO.creations(order.toString())).isZero();
    }

    @Test
    void sellerWithoutProfileIsSkipped() {
        UUID unknown = UUID.randomUUID();
        UUID known = seller("MG");
        UUID order = placeOrder(CPF, "PR", new Item(unknown, "cafe", 4590, 1), new Item(known, "cafe", 4590, 1));
        confirmQuietly(order);

        issuer.issueFor(order);

        assertThat(invoice(order, unknown).status()).isEqualTo(InvoiceStatus.SKIPPED);
        assertThat(invoice(order, unknown).reason()).isEqualTo("SELLER_NOT_SET_UP");
        assertThat(invoice(order, known).status()).isEqualTo(InvoiceStatus.AUTHORIZED);
    }

    @Test
    void lineWithoutNcmIsSkipped() {
        UUID seller = seller("MG");
        UUID order = placeOrder(CPF, "PR", new Item(seller, "cafe", 4590, 1), new Item(seller, "brinquedos", 1990, 1));
        confirmQuietly(order);

        issuer.issueFor(order);

        assertThat(invoice(order, seller).status()).isEqualTo(InvoiceStatus.SKIPPED);
        assertThat(invoice(order, seller).reason()).isEqualTo("NO_NCM");
        assertThat(TALAO.creations(order.toString())).isZero();
    }

    @Test
    void rejectionIsStoredWithItsCode() {
        UUID seller = seller("MG");
        UUID order = placeOrder(CPF, "PR", new Item(seller, "cafe", 4590, 1));
        confirmQuietly(order);
        TALAO.rejectNextWith(201, "recipient tax ID 52998224725 has invalid check digits or length");

        issuer.issueFor(order);

        StoredInvoice invoice = invoice(order, seller);
        assertThat(invoice.status()).isEqualTo(InvoiceStatus.REJECTED);
        assertThat(invoice.reason()).isEqualTo("201: recipient tax ID 52998224725 has invalid check digits or length");
        assertThat(invoice.number()).isEqualTo(1L);
        assertThat(invoice.talaoInvoiceId()).isNotNull();
    }

    @Test
    void talao422IsStoredAsFailed() {
        UUID seller = seller("MG");
        UUID order = placeOrder(CPF, "PR", new Item(seller, "cafe", 4590, 1));
        confirmQuietly(order);
        TALAO.refuseNextWith(422, "items[0].sku must be at most 60 characters");

        issuer.issueFor(order);

        assertThat(invoice(order, seller)).isEqualTo(new StoredInvoice(order, seller, InvoiceStatus.FAILED, null, null,
                null, null, "items[0].sku must be at most 60 characters"));
    }

    @Test
    void talaoUrlPointingElsewhereIsRetriedNotFailed() {
        UUID seller = seller("MG");
        UUID order = placeOrder(CPF, "PR", new Item(seller, "cafe", 4590, 1));
        confirmQuietly(order);
        TALAO.notTalao(true);

        assertThatThrownBy(() -> issuer.issueFor(order)).isInstanceOf(TalaoUnavailableException.class);
        assertThat(invoices(order)).isEmpty();
    }

    @Test
    void longNameAndSkuAreCutTo60CharactersWithoutSplittingAnEmoji() {
        UUID seller = seller("MG");
        UUID order = placeOrder(CPF, "PR", new Item(seller, "cafe", 4590, 1));
        confirmQuietly(order);
        // The emoji is two chars at positions 59 and 60: cutting at 60 would leave half of it.
        String a59 = "A".repeat(59);
        jdbc.sql("UPDATE customer_order SET buyer_name = :n WHERE id = :o").param("n", a59 + "\uD83D\uDE00 Lima")
                .param("o", order).update();
        jdbc.sql("UPDATE order_line SET sku = :s WHERE order_id = :o").param("s", "S".repeat(64)).param("o", order)
                .update();

        issuer.issueFor(order);

        JsonNode request = TALAO.invoice(invoice(order, seller).talaoInvoiceId()).request();
        assertThat(request.get("recipient").get("name").asText()).isEqualTo(a59);
        assertThat(firstItem(TALAO.invoice(invoice(order, seller).talaoInvoiceId())).get("sku").asText())
                .isEqualTo("S".repeat(60));
    }

    @Test
    void skuWithAnEmojiAtTheLimitKeepsItWhole() {
        UUID seller = seller("MG");
        UUID order = placeOrder(CPF, "PR", new Item(seller, "cafe", 4590, 1));
        confirmQuietly(order);
        String sku = "S".repeat(58) + "\uD83D\uDE00";
        jdbc.sql("UPDATE order_line SET sku = :s WHERE order_id = :o").param("s", sku + "XYZ").param("o", order)
                .update();

        issuer.issueFor(order);

        assertThat(firstItem(TALAO.invoice(invoice(order, seller).talaoInvoiceId())).get("sku").asText()).isEqualTo(sku);
    }

    @Test
    void invoiceCancelledInTalaoIsStoredAsFailedWithItsNumber() {
        UUID seller = seller("MG");
        UUID order = placeOrder(CPF, "PR", new Item(seller, "cafe", 4590, 1));
        confirmQuietly(order);
        issuer.issueFor(order);
        StoredInvoice issued = invoice(order, seller);
        TALAO.cancel(issued.talaoInvoiceId());
        // The row is gone (deleted by hand, or the crash before the insert) and the event is replayed.
        jdbc.sql("DELETE FROM order_invoice WHERE order_id = :o").param("o", order).update();

        issuer.issueFor(order);

        assertThat(invoice(order, seller)).isEqualTo(new StoredInvoice(order, seller, InvoiceStatus.FAILED,
                issued.talaoInvoiceId(), issued.series(), issued.number(), issued.accessKey(),
                "Talão returned the invoice as CANCELLED"));
    }

    @Test
    void listenerIssuesForAConfirmedOrderEndToEnd() {
        UUID seller = seller("SP");
        UUID order = placeOrder(CPF, "PR", new Item(seller, "moda", 8900, 1));

        assertThat(pay(order, "k1", card("4111111111111111")).getBody().get("status").asText()).isEqualTo("CONFIRMED");

        await().atMost(Duration.ofSeconds(30)).untilAsserted(
                () -> assertThat(invoices(order)).singleElement()
                        .satisfies(i -> assertThat(i.status()).isEqualTo(InvoiceStatus.AUTHORIZED)));
    }

    @Test
    void malformedEventIsSkipped() {
        UUID seller = seller("SP");
        UUID order = placeOrder(CPF, "PR", new Item(seller, "moda", 8900, 1));
        // Same key, so the same partition: the good event only arrives if the bad one is skipped.
        var config = Map.<String, Object>of(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        try (var producer = new KafkaProducer<>(config, new StringSerializer(), new StringSerializer())) {
            var bad = new ProducerRecord<String, String>(OrderEvents.TOPIC, order.toString(), "{\"orderId\":\"not-a-uuid\"}");
            bad.headers().add("message-type", OrderEvents.ORDER_CONFIRMED.getBytes(StandardCharsets.UTF_8));
            producer.send(bad);
        }

        pay(order, "k1", card("4111111111111111"));

        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(invoices(order)).hasSize(1));
    }
}
