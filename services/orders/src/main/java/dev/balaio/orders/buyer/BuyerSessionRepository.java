package dev.balaio.orders.buyer;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class BuyerSessionRepository {

    private final JdbcClient jdbc;

    BuyerSessionRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    void insert(UUID id, UUID buyerId, byte[] tokenHash, byte[] passHash, Instant expiresAt) {
        jdbc.sql("""
                        INSERT INTO buyer_session (id, buyer_id, token_hash, support_pass_hash, expires_at)
                        VALUES (:id, :buyer, :token, :pass, :expires)
                        """)
                .param("id", id).param("buyer", buyerId).param("token", tokenHash).param("pass", passHash)
                .param("expires", Timestamp.from(expiresAt)).update();
    }

    /** The live session whose session token hashes to {@code tokenHash}. */
    Optional<CurrentBuyer> bySessionToken(byte[] tokenHash, Instant now) {
        return find("token_hash", tokenHash, now);
    }

    /** The live session whose support pass hashes to {@code passHash}. */
    Optional<CurrentBuyer> bySupportPass(byte[] passHash, Instant now) {
        return find("support_pass_hash", passHash, now);
    }

    void delete(UUID sessionId) {
        jdbc.sql("DELETE FROM buyer_session WHERE id = :id").param("id", sessionId).update();
    }

    private Optional<CurrentBuyer> find(String column, byte[] hash, Instant now) {
        return jdbc.sql("SELECT id, buyer_id FROM buyer_session WHERE " + column + " = :h AND expires_at > :now")
                .param("h", hash).param("now", Timestamp.from(now))
                .query((rs, n) -> new CurrentBuyer(rs.getObject("buyer_id", UUID.class), rs.getObject("id", UUID.class)))
                .optional();
    }
}
