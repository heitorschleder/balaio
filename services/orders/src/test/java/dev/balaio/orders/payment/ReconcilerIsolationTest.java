package dev.balaio.orders.payment;

import static dev.balaio.orders.TestCarts.buyer;
import static dev.balaio.orders.TestCarts.newCart;
import static dev.balaio.orders.TestCarts.setItem;
import static org.assertj.core.api.Assertions.assertThat;

import dev.balaio.orders.IntegrationTestBase;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

class ReconcilerIsolationTest extends IntegrationTestBase {

    private static final String APPROVED = "4111111111111111";

    @Autowired
    Reconciler reconciler;

    @Autowired
    OrderSaga saga;

    @Autowired
    DataSource dataSource;

    @Test
    void oneOrderWhoseCancelThrowsDoesNotStopThePass() {
        UUID poison = order(1000, 1);
        UUID other = order(4590, 1);
        VINTEM.failCaptures(true);
        pay(other, "k1", card(APPROVED));
        VINTEM.failCaptures(false);
        jdbc.sql("""
                        CREATE FUNCTION poison_cancel() RETURNS trigger AS $$
                        BEGIN
                            IF NEW.id = '%s' AND NEW.status = 'CANCELLED' THEN
                                RAISE EXCEPTION 'simulated failure cancelling %%', NEW.id;
                            END IF;
                            RETURN NEW;
                        END $$ LANGUAGE plpgsql""".formatted(poison)).update();
        jdbc.sql("CREATE TRIGGER poison_cancel BEFORE UPDATE ON customer_order FOR EACH ROW EXECUTE FUNCTION poison_cancel()")
                .update();
        try {
            expire(poison);
            makeChecksDue();

            reconciler.runOnce();

            assertThat(getOrder(other).get("status").asText()).isEqualTo("CONFIRMED");
            assertThat(getOrder(poison).get("status").asText()).isEqualTo("AWAITING_PAYMENT");
            // The poison order is not counted, so the job does not loop on it within one tick.
            assertThat(reconciler.runOnce()).isZero();
        } finally {
            jdbc.sql("DROP TRIGGER poison_cancel ON customer_order").update();
            jdbc.sql("DROP FUNCTION poison_cancel()").update();
        }
    }

    @Test
    void releaseLocksStockRowsInProductOrder() throws Exception {
        UUID[] products = twoProductsHighFirst();
        UUID orderId = checkout(products);
        try (Connection holder = lock(products[0])) {
            var cancel = CompletableFuture.runAsync(() -> saga.cancel(orderId, CancelReason.EXPIRED));
            Thread.sleep(500);
            assertThat(cancel).isNotDone();
            // While waiting for the lower product, the release has not touched the higher one.
            assertThat(lockableNow(products[1])).isTrue();
            holder.rollback();
            cancel.get(10, TimeUnit.SECONDS);
        }
        assertThat(available(products[0])).isEqualTo(10);
        assertThat(available(products[1])).isEqualTo(10);
    }

    @Test
    void checkoutTakesStockRowsInTheSameOrder() throws Exception {
        UUID[] products = twoProductsHighFirst();
        UUID cart = newCart(api());
        setItem(api(), cart, products[0], 1);
        setItem(api(), cart, products[1], 1);
        try (Connection holder = lock(products[0])) {
            var checkout = CompletableFuture.runAsync(() -> api().post().uri("/carts/{c}/checkout", cart)
                    .contentType(MediaType.APPLICATION_JSON).body(buyer()).retrieve().toBodilessEntity());
            Thread.sleep(500);
            assertThat(checkout).isNotDone();
            assertThat(lockableNow(products[1])).isTrue();
            holder.rollback();
            checkout.get(10, TimeUnit.SECONDS);
        }
        assertThat(available(products[0])).isEqualTo(9);
    }

    /** Two products, [lower, higher] in the database's uuid order, whose stock rows are written higher first. */
    private UUID[] twoProductsHighFirst() {
        UUID a = CATALOG.add("Produto A", 1000).id();
        UUID b = CATALOG.add("Produto B", 2000).id();
        // Postgres compares uuids byte by byte, which is the order of their lowercase hex strings.
        UUID low = a.toString().compareTo(b.toString()) < 0 ? a : b;
        UUID high = low == a ? b : a;
        stock(high, 10);
        stock(low, 10);
        return new UUID[] {low, high};
    }

    private UUID checkout(UUID[] products) {
        UUID cart = newCart(api());
        for (UUID p : products) {
            setItem(api(), cart, p, 1);
        }
        var order = api().post().uri("/carts/{c}/checkout", cart).contentType(MediaType.APPLICATION_JSON).body(buyer())
                .retrieve().body(com.fasterxml.jackson.databind.JsonNode.class);
        return UUID.fromString(order.get("id").asText());
    }

    private Connection lock(UUID productId) throws SQLException {
        Connection c = dataSource.getConnection();
        c.setAutoCommit(false);
        try (var st = c.prepareStatement("SELECT 1 FROM stock WHERE product_id = ? FOR UPDATE")) {
            st.setObject(1, productId);
            st.executeQuery();
        }
        return c;
    }

    private boolean lockableNow(UUID productId) throws SQLException {
        try (Connection c = dataSource.getConnection()) {
            c.setAutoCommit(false);
            try (var st = c.prepareStatement("SELECT 1 FROM stock WHERE product_id = ? FOR UPDATE NOWAIT")) {
                st.setObject(1, productId);
                st.executeQuery();
                return true;
            } catch (SQLException e) {
                return false;
            } finally {
                c.rollback();
            }
        }
    }
}
