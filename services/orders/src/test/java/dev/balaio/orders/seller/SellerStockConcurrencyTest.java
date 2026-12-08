package dev.balaio.orders.seller;

import static org.assertj.core.api.Assertions.assertThat;

import dev.balaio.orders.IntegrationTestBase;
import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

class SellerStockConcurrencyTest extends IntegrationTestBase {

    @Test
    void parallelWriteOffsNeverGoNegative() throws Exception {
        String key = "bk_test_" + UUID.randomUUID().toString().replace("-", "");
        var seller = CATALOG.addSeller(key, "Loja A (sample)");
        var grinder = CATALOG.addFor(seller, "Moedor", "ACTIVE");
        stock(grinder.id(), 10);

        var tasks = new ArrayList<Callable<Integer>>();
        for (int i = 0; i < 10; i++) {
            tasks.add(() -> api().post().uri("/seller/stock/{p}/adjustments", grinder.id())
                    .contentType(MediaType.APPLICATION_JSON).header("Authorization", "Bearer " + key)
                    .header("Idempotency-Key", UUID.randomUUID().toString())
                    .body(Map.of("delta", -3, "reason", "damaged")).retrieve().toBodilessEntity()
                    .getStatusCode().value());
        }
        var statuses = new ArrayList<Integer>();
        try (var pool = Executors.newFixedThreadPool(10)) {
            for (Future<Integer> f : pool.invokeAll(tasks)) {
                statuses.add(f.get());
            }
        }

        assertThat(statuses).filteredOn(s -> s == 201).hasSize(3);
        assertThat(statuses).filteredOn(s -> s == 409).hasSize(7);
        assertThat(available(grinder.id())).isEqualTo(1);
    }
}
