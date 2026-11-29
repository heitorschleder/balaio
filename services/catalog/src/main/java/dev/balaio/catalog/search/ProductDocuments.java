package dev.balaio.catalog.search;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Reads the current state of products, denormalized with seller and category names, for indexing. */
@Repository
public class ProductDocuments {

    private final JdbcClient jdbc;

    public ProductDocuments(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<ProductDocument> load(Collection<UUID> productIds) {
        return jdbc.sql("""
                SELECT p.id, p.version, p.title, p.description, p.category_slug, c.name AS category_name,
                       s.id AS seller_id, s.slug AS seller_slug, s.name AS seller_name,
                       p.price_minor, p.currency, p.status, p.created_at
                  FROM product p
                  JOIN category c ON c.slug = p.category_slug
                  JOIN seller s ON s.id = p.seller_id
                 WHERE p.id = ANY(:ids)""")
                .param("ids", productIds.toArray(UUID[]::new))
                .query((rs, row) -> new ProductDocument(
                        rs.getObject("id", UUID.class),
                        rs.getLong("version"),
                        rs.getString("title"),
                        rs.getString("description"),
                        rs.getString("category_slug"),
                        rs.getString("category_name"),
                        rs.getObject("seller_id", UUID.class),
                        rs.getString("seller_slug"),
                        rs.getString("seller_name"),
                        rs.getLong("price_minor"),
                        rs.getString("currency"),
                        rs.getString("status"),
                        rs.getTimestamp("created_at").toInstant()))
                .list();
    }
}
