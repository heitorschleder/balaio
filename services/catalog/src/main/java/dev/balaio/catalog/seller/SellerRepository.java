package dev.balaio.catalog.seller;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class SellerRepository {

    private static final String COLUMNS = "s.id, s.slug, s.name, s.created_at";

    private final JdbcClient jdbc;

    public SellerRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Inserts the seller; returns false when the slug is taken. */
    boolean insert(Seller seller) {
        return jdbc.sql("""
                INSERT INTO seller (id, slug, name, created_at) VALUES (:id, :slug, :name, :createdAt)
                ON CONFLICT (slug) DO NOTHING
                """)
                .param("id", seller.id())
                .param("slug", seller.slug())
                .param("name", seller.name())
                .param("createdAt", java.sql.Timestamp.from(seller.createdAt()))
                .update() == 1;
    }

    void insertApiKey(UUID sellerId, String secretHash, String hint) {
        jdbc.sql("INSERT INTO seller_api_key (id, seller_id, secret_hash, hint) VALUES (:id, :sellerId, :hash, :hint)")
                .param("id", UUID.randomUUID())
                .param("sellerId", sellerId)
                .param("hash", secretHash)
                .param("hint", hint)
                .update();
    }

    public Optional<Seller> findBySlug(String slug) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM seller s WHERE s.slug = :slug")
                .param("slug", slug)
                .query(SellerRepository::map)
                .optional();
    }

    public Optional<Seller> findByApiKeyHash(String secretHash) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM seller s JOIN seller_api_key k ON k.seller_id = s.id WHERE k.secret_hash = :hash")
                .param("hash", secretHash)
                .query(SellerRepository::map)
                .optional();
    }

    long countActiveProducts(UUID sellerId) {
        return jdbc.sql("SELECT count(*) FROM product WHERE seller_id = :id AND status = 'ACTIVE'")
                .param("id", sellerId)
                .query(Long.class)
                .single();
    }

    static Seller map(ResultSet rs, int row) throws SQLException {
        return new Seller(rs.getObject("id", UUID.class), rs.getString("slug"), rs.getString("name"),
                rs.getTimestamp("created_at").toInstant());
    }
}
