package dev.balaio.catalog.product;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ProductImageRepository {

    private final JdbcClient jdbc;

    public ProductImageRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    List<ProductImage> imagesOf(UUID productId) {
        return jdbc.sql("SELECT url, alt FROM product_image WHERE product_id = :id ORDER BY position")
                .param("id", productId)
                .query((rs, row) -> new ProductImage(rs.getString("url"), rs.getString("alt")))
                .list();
    }

    /** The main image of each product that has one, in one query (a search page needs all of them). */
    public Map<UUID, ProductImage> firstImages(Collection<UUID> productIds) {
        Map<UUID, ProductImage> first = new HashMap<>();
        if (productIds.isEmpty()) {
            return first;
        }
        jdbc.sql("""
                SELECT DISTINCT ON (product_id) product_id, url, alt
                  FROM product_image
                 WHERE product_id IN (:ids)
                 ORDER BY product_id, position""")
                .param("ids", productIds)
                .query((rs, row) -> first.put(rs.getObject("product_id", UUID.class),
                        new ProductImage(rs.getString("url"), rs.getString("alt"))))
                .list();
        return first;
    }
}
