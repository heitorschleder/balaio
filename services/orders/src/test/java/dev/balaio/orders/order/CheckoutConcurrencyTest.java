package dev.balaio.orders.order;

import static dev.balaio.orders.TestCarts.buyer;
import static dev.balaio.orders.TestCarts.newCart;
import static dev.balaio.orders.TestCarts.setItem;
import static org.assertj.core.api.Assertions.assertThat;

import dev.balaio.orders.IntegrationTestBase;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

class CheckoutConcurrencyTest extends IntegrationTestBase {

    @Test
    void tenBuyersThreeUnits() throws Exception {
        var lamp = CATALOG.add("Luminária de mesa", 18900);
        var pen = CATALOG.add("Caneta", 900);
        stock(lamp.id(), 3);
        stock(pen.id(), 100);
        List<UUID> carts = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            UUID cart = newCart(api());
            // Half the carts list the products in the other order, to catch lock-order deadlocks.
            if (i % 2 == 0) {
                setItem(api(), cart, lamp.id(), 1);
                setItem(api(), cart, pen.id(), 1);
            } else {
                setItem(api(), cart, pen.id(), 1);
                setItem(api(), cart, lamp.id(), 1);
            }
            carts.add(cart);
        }

        var start = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        try (var pool = Executors.newFixedThreadPool(10)) {
            for (UUID cart : carts) {
                results.add(pool.submit(() -> {
                    start.await();
                    return api().post().uri("/carts/{c}/checkout", cart).contentType(MediaType.APPLICATION_JSON)
                            .body(buyer()).retrieve().toBodilessEntity().getStatusCode().value();
                }));
            }
            start.countDown();
        }
        List<Integer> statuses = new ArrayList<>();
        for (var result : results) {
            statuses.add(result.get());
        }

        assertThat(statuses).filteredOn(s -> s == 201).hasSize(3);
        assertThat(statuses).filteredOn(s -> s == 409).hasSize(7);
        assertThat(available(lamp.id())).isZero();
        assertThat(available(pen.id())).isEqualTo(97);
        long reserved = jdbc.sql("SELECT coalesce(sum(quantity), 0) FROM reservation WHERE product_id = :p")
                .param("p", lamp.id()).query(Long.class).single();
        assertThat(reserved).isEqualTo(3);
    }
}
