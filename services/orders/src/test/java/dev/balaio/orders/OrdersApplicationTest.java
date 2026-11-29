package dev.balaio.orders;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class OrdersApplicationTest extends IntegrationTestBase {

    @Test
    void migrationsApplied() {
        var tables = jdbc.sql("SELECT table_name FROM information_schema.tables WHERE table_schema = 'public'")
                .query(String.class).list();
        assertThat(tables).contains("cart", "cart_item", "stock", "customer_order", "order_line", "reservation",
                "payment_attempt", "webhook_event");
    }
}
