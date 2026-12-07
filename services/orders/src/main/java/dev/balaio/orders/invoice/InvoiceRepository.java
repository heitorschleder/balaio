package dev.balaio.orders.invoice;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class InvoiceRepository {

    private static final String COLUMNS = "order_id, seller_id, status, talao_invoice_id, series, number, access_key, reason";

    private final JdbcClient jdbc;

    InvoiceRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Optional<FiscalProfile> profile(UUID sellerId) {
        return jdbc.sql("""
                        SELECT seller_id, cnpj, legal_name, state_registration, uf, regime, talao_issuer_id
                        FROM seller_fiscal_profile WHERE seller_id = :id
                        """)
                .param("id", sellerId).query(FiscalProfile.class).optional();
    }

    void setIssuer(UUID sellerId, UUID issuerId) {
        jdbc.sql("UPDATE seller_fiscal_profile SET talao_issuer_id = :issuer WHERE seller_id = :id")
                .param("id", sellerId).param("issuer", issuerId).update();
    }

    boolean exists(UUID orderId, UUID sellerId) {
        return find(orderId, sellerId).isPresent();
    }

    /** Does nothing when the order and seller already have a row: the first one stays. */
    void insert(StoredInvoice invoice) {
        jdbc.sql("""
                        INSERT INTO order_invoice (order_id, seller_id, status, talao_invoice_id, series, number, access_key, reason)
                        VALUES (:order, :seller, :status, :invoice, :series, :number, :accessKey, :reason)
                        ON CONFLICT (order_id, seller_id) DO NOTHING
                        """)
                .param("order", invoice.orderId()).param("seller", invoice.sellerId())
                .param("status", invoice.status().name()).param("invoice", invoice.talaoInvoiceId())
                .param("series", invoice.series()).param("number", invoice.number())
                .param("accessKey", invoice.accessKey()).param("reason", invoice.reason())
                .update();
    }

    public List<StoredInvoice> forOrder(UUID orderId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM order_invoice WHERE order_id = :order")
                .param("order", orderId).query(StoredInvoice.class).list();
    }

    Optional<StoredInvoice> find(UUID orderId, UUID sellerId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM order_invoice WHERE order_id = :order AND seller_id = :seller")
                .param("order", orderId).param("seller", sellerId).query(StoredInvoice.class).optional();
    }

    /** Records how an AUTHORIZED invoice ended after a refund; a row that is no longer AUTHORIZED is left as it is. */
    void settleCancellation(UUID orderId, UUID sellerId, InvoiceStatus status, String reason) {
        jdbc.sql("""
                        UPDATE order_invoice SET status = :status, reason = :reason
                        WHERE order_id = :order AND seller_id = :seller AND status = 'AUTHORIZED'
                        """)
                .param("order", orderId).param("seller", sellerId).param("status", status.name()).param("reason", reason)
                .update();
    }
}
