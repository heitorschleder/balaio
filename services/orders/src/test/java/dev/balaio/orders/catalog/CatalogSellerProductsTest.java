package dev.balaio.orders.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.balaio.orders.IntegrationTestBase;
import dev.balaio.orders.error.OrdersException;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** The catalog's seller API, called with the seller's own key: only that seller's products, drafts included. */
class CatalogSellerProductsTest extends IntegrationTestBase {

    @Autowired
    CatalogClient catalog;

    private static String newKey() {
        return "bk_test_" + UUID.randomUUID().toString().replace("-", "");
    }

    @Test
    void listsOnlyTheKeysProducts() {
        String key = newKey();
        var seller = CATALOG.addSeller(key, "Loja A (sample)");
        var other = CATALOG.addSeller(newKey(), "Loja B (sample)");
        var mine = CATALOG.addFor(seller, "Moedor", "ACTIVE");
        CATALOG.addFor(other, "Chaleira", "ACTIVE");

        var products = catalog.sellerProducts(key, 1, 20);

        assertThat(products).extracting(CatalogSellerProduct::id).containsExactly(mine.id());
        assertThat(products.getFirst().sku()).isEqualTo(mine.sku());
        assertThat(products.getFirst().title()).isEqualTo("Moedor");
        assertThat(products.getFirst().status()).isEqualTo("ACTIVE");
    }

    @Test
    void anotherSellersProductIsEmpty() {
        String key = newKey();
        CATALOG.addSeller(key, "Loja A (sample)");
        var other = CATALOG.addSeller(newKey(), "Loja B (sample)");
        var theirs = CATALOG.addFor(other, "Chaleira", "ACTIVE");

        assertThat(catalog.sellerProduct(key, theirs.id())).isEmpty();
        assertThat(catalog.sellerProduct(key, UUID.randomUUID())).isEmpty();
    }

    @Test
    void draftIsFound() {
        String key = newKey();
        var seller = CATALOG.addSeller(key, "Loja A (sample)");
        var draft = CATALOG.addFor(seller, "Prensa francesa", "DRAFT");

        assertThat(catalog.sellerProduct(key, draft.id())).hasValueSatisfying(p -> assertThat(p.status()).isEqualTo("DRAFT"));
    }

    @Test
    void catalogDownThrowsCatalogUnavailable() {
        String key = newKey();
        CATALOG.addSeller(key, "Loja A (sample)");
        CATALOG.down(true);

        assertThatThrownBy(() -> catalog.sellerProducts(key, 1, 20))
                .isInstanceOfSatisfying(OrdersException.class, e -> assertThat(e.slug()).isEqualTo("catalog-unavailable"));
        assertThatThrownBy(() -> catalog.sellerProduct(key, UUID.randomUUID()))
                .isInstanceOfSatisfying(OrdersException.class, e -> assertThat(e.slug()).isEqualTo("catalog-unavailable"));
    }
}
