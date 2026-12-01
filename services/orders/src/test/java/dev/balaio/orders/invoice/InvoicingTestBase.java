package dev.balaio.orders.invoice;

import com.fasterxml.jackson.databind.JsonNode;
import dev.balaio.orders.IntegrationTestBase;
import dev.balaio.orders.TestCarts;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * The orders service with invoicing on, against {@link FakeTalao}. Every test makes its own sellers (each with
 * a fresh CNPJ, so a fresh Talão issuer) and orders.
 */
abstract class InvoicingTestBase extends IntegrationTestBase {

    static final FakeTalao TALAO = new FakeTalao();
    static final String CPF = "529.982.247-25";

    /** One product in an order: {@code seller} from {@link #seller}, {@code category} a catalog slug. */
    record Item(UUID seller, String category, long priceMinor, int quantity) {}

    @DynamicPropertySource
    static void talao(DynamicPropertyRegistry registry) {
        registry.add("orders.talao.url", TALAO::url);
    }

    @BeforeEach
    void resetTalao() {
        TALAO.reset();
    }

    /** A seller with a fiscal profile in {@code uf} and no Talão issuer yet; returns its id. */
    UUID seller(String uf) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                        INSERT INTO seller_fiscal_profile (seller_id, cnpj, legal_name, state_registration, uf, regime)
                        VALUES (:id, :cnpj, :name, '0012345670011', :uf, 'LUCRO_REAL')
                        """)
                .param("id", id).param("cnpj", FakeTalao.newCnpj()).param("name", "Loja " + uf + " Ltda (sample data)")
                .param("uf", uf).update();
        return id;
    }

    String cnpj(UUID seller) {
        return jdbc.sql("SELECT cnpj FROM seller_fiscal_profile WHERE seller_id = :id").param("id", seller)
                .query(String.class).single();
    }

    /** A checked-out, unpaid order shipping to {@code state}; {@code taxId} may be null. */
    UUID placeOrder(String taxId, String state, Item... items) {
        UUID cart = TestCarts.newCart(api());
        for (Item item : items) {
            var product = CATALOG.add("Produto " + item.category(), item.priceMinor(), item.seller(),
                    "Loja " + item.seller().toString().substring(0, 8) + " (sample)", item.category());
            stock(product.id(), 10);
            TestCarts.setItem(api(), cart, product.id(), item.quantity());
        }
        var buyer = new HashMap<String, Object>(Map.of("name", "Ana Lima", "email", "ana@example.com"));
        if (taxId != null) {
            buyer.put("taxId", taxId);
        }
        var address = new HashMap<>(TestCarts.address());
        address.put("state", state);
        JsonNode order = api().post().uri("/carts/{c}/checkout", cart).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("buyer", buyer, "shippingAddress", address)).retrieve().body(JsonNode.class);
        return UUID.fromString(order.get("id").asText());
    }

    /**
     * Marks the order paid without the payment flow, so no {@code order.confirmed} is published and the
     * listener stays out of a test that calls {@link InvoiceIssuer} itself.
     */
    void confirmQuietly(UUID orderId) {
        jdbc.sql("UPDATE customer_order SET status = 'CONFIRMED' WHERE id = :id").param("id", orderId).update();
    }

    List<StoredInvoice> invoices(UUID orderId) {
        return jdbc.sql("""
                        SELECT order_id, seller_id, status, talao_invoice_id, series, number, access_key, reason
                        FROM order_invoice WHERE order_id = :id ORDER BY seller_id
                        """)
                .param("id", orderId).query(StoredInvoice.class).list();
    }

    StoredInvoice invoice(UUID orderId, UUID seller) {
        return invoices(orderId).stream().filter(i -> i.sellerId().equals(seller)).findFirst().orElseThrow();
    }
}
