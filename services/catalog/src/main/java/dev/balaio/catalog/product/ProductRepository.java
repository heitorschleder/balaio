package dev.balaio.catalog.product;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ProductRepository {

    private static final String COLUMNS = """
            id, seller_id, sku, title, description, category_slug, price_minor, currency, status, version,
            created_at, updated_at""";

    private final JdbcClient jdbc;

    public ProductRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Inserts a new product; returns empty when the seller already has this SKU. */
    Optional<Product> insert(UUID sellerId, ProductRequest request, ProductStatus status) {
        return jdbc.sql("""
                INSERT INTO product (id, seller_id, sku, title, description, category_slug, price_minor, currency, status)
                VALUES (:id, :sellerId, :sku, :title, :description, :category, :price, :currency, :status)
                ON CONFLICT (seller_id, sku) DO NOTHING
                RETURNING\s""" + COLUMNS)
                .param("id", UUID.randomUUID())
                .param("sellerId", sellerId)
                .param("sku", request.sku())
                .param("title", request.title())
                .param("description", request.descriptionOrEmpty())
                .param("category", request.categorySlug())
                .param("price", request.priceMinor())
                .param("currency", request.currency())
                .param("status", status.name())
                .query(ProductRepository::map)
                .optional();
    }

    /** Compare-and-set on {@code version}; returns empty when the row is missing, not the seller's, or newer. */
    Optional<Product> update(UUID sellerId, UUID id, long expectedVersion, ProductRequest request, ProductStatus status) {
        return jdbc.sql("""
                UPDATE product SET title = :title, description = :description, category_slug = :category,
                       price_minor = :price, currency = :currency, status = :status,
                       version = version + 1, updated_at = now()
                WHERE id = :id AND seller_id = :sellerId AND version = :version
                RETURNING\s""" + COLUMNS)
                .param("id", id)
                .param("sellerId", sellerId)
                .param("version", expectedVersion)
                .param("title", request.title())
                .param("description", request.descriptionOrEmpty())
                .param("category", request.categorySlug())
                .param("price", request.priceMinor())
                .param("currency", request.currency())
                .param("status", status.name())
                .query(ProductRepository::map)
                .optional();
    }

    Optional<Product> findOwn(UUID sellerId, UUID id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM product WHERE id = :id AND seller_id = :sellerId")
                .param("id", id)
                .param("sellerId", sellerId)
                .query(ProductRepository::map)
                .optional();
    }

    Optional<UUID> findIdBySku(UUID sellerId, String sku) {
        return jdbc.sql("SELECT id FROM product WHERE seller_id = :sellerId AND sku = :sku")
                .param("sellerId", sellerId)
                .param("sku", sku)
                .query(UUID.class)
                .optional();
    }

    List<Product> listOwn(UUID sellerId, ProductStatus status, int limit, int offset) {
        return jdbc.sql("SELECT " + COLUMNS + """
                 FROM product
                WHERE seller_id = :sellerId AND (CAST(:status AS TEXT) IS NULL OR status = :status)
                ORDER BY created_at DESC, id DESC
                LIMIT :limit OFFSET :offset""")
                .param("sellerId", sellerId)
                .param("status", status == null ? null : status.name())
                .param("limit", limit)
                .param("offset", offset)
                .query(ProductRepository::map)
                .list();
    }

    SellerProductController.Summary countsByStatus(UUID sellerId) {
        return jdbc.sql("""
                SELECT count(*) FILTER (WHERE status = 'ACTIVE')   AS active,
                       count(*) FILTER (WHERE status = 'DRAFT')    AS draft,
                       count(*) FILTER (WHERE status = 'ARCHIVED') AS archived
                  FROM product WHERE seller_id = :sellerId""")
                .param("sellerId", sellerId)
                .query((rs, row) -> new SellerProductController.Summary(
                        rs.getLong("active"), rs.getLong("draft"), rs.getLong("archived")))
                .single();
    }

    Optional<PublicProduct> findPublic(UUID id) {
        return jdbc.sql("""
                SELECT p.id, p.sku, p.title, p.description, p.price_minor, p.currency, p.updated_at,
                       c.slug AS category_slug, c.name AS category_name,
                       s.id AS seller_id, s.slug AS seller_slug, s.name AS seller_name
                  FROM product p
                  JOIN category c ON c.slug = p.category_slug
                  JOIN seller s ON s.id = p.seller_id
                 WHERE p.id = :id AND p.status = 'ACTIVE'""")
                .param("id", id)
                .query((rs, row) -> new PublicProduct(
                        rs.getObject("id", UUID.class),
                        rs.getString("sku"),
                        rs.getString("title"),
                        rs.getString("description"),
                        new Category(rs.getString("category_slug"), rs.getString("category_name")),
                        rs.getLong("price_minor"),
                        rs.getString("currency"),
                        new PublicProduct.SellerSummary(rs.getObject("seller_id", UUID.class),
                                rs.getString("seller_slug"), rs.getString("seller_name")),
                        List.of(),
                        rs.getTimestamp("updated_at").toInstant()))
                .optional();
    }

    static Product map(ResultSet rs, int row) throws SQLException {
        return new Product(
                rs.getObject("id", UUID.class),
                rs.getObject("seller_id", UUID.class),
                rs.getString("sku"),
                rs.getString("title"),
                rs.getString("description"),
                rs.getString("category_slug"),
                rs.getLong("price_minor"),
                rs.getString("currency"),
                ProductStatus.valueOf(rs.getString("status")),
                rs.getLong("version"),
                rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant());
    }
}
