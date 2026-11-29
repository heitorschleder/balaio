package dev.balaio.catalog.product;

import static dev.balaio.catalog.TestProducts.body;
import static org.assertj.core.api.Assertions.assertThat;

import dev.balaio.catalog.IntegrationTestBase;
import dev.balaio.catalog.TestProducts;
import dev.balaio.catalog.TestSellers;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatusCode;

class ProductConcurrencyTest extends IntegrationTestBase {

    @Test
    void parallelUpdatesWithSameVersion() throws Exception {
        var seller = TestSellers.create(api());
        UUID id = TestProducts.create(api(), seller, body("CON-1", "Liquidificador", "cozinha", 19990, null));
        var start = new CountDownLatch(1);
        List<Callable<HttpStatusCode>> calls = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            long price = 19000 + i;
            calls.add(() -> {
                start.await();
                return TestProducts.put(api(), seller, id, "\"1\"", body("CON-1", "Liquidificador", "cozinha", price, null))
                        .getStatusCode();
            });
        }
        try (var pool = Executors.newFixedThreadPool(10)) {
            List<Future<HttpStatusCode>> futures = calls.stream().map(pool::submit).toList();
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (var future : futures) {
                statuses.add(future.get().value());
            }
            assertThat(statuses).filteredOn(s -> s == 200).hasSize(1);
            assertThat(statuses).filteredOn(s -> s == 412).hasSize(9);
        }
        assertThat(jdbc.sql("SELECT version FROM product WHERE id = :id").param("id", id).query(Long.class).single())
                .isEqualTo(2L);
    }
}
