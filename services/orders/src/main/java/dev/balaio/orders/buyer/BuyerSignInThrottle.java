package dev.balaio.orders.buyer;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Failed sign-ins per email hash. Callers hold a transaction around a check and its update. */
@Repository
class BuyerSignInThrottle {

    private final JdbcClient jdbc;

    BuyerSignInThrottle(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Locks the row (if any) for the rest of the transaction and returns its lock end. */
    Optional<Instant> lockedUntil(byte[] emailHash) {
        return jdbc.sql("SELECT locked_until FROM buyer_sign_in_throttle WHERE email_hash = :h FOR UPDATE")
                .param("h", emailHash)
                .query((rs, n) -> Optional.ofNullable(rs.getTimestamp("locked_until")).map(Timestamp::toInstant))
                .optional().flatMap(o -> o);
    }

    /**
     * Counts a failure. The {@code max}-th failure in a row (counted since the last success or lock) locks the
     * email until {@code lockUntil} and starts the count again.
     */
    void recordFailure(byte[] emailHash, int max, Instant lockUntil, Instant now) {
        jdbc.sql("""
                        INSERT INTO buyer_sign_in_throttle (email_hash, failures, locked_until, last_failed_at)
                        VALUES (:h, 1, CASE WHEN 1 >= :max THEN CAST(:lock AS timestamptz) END, :now)
                        ON CONFLICT (email_hash) DO UPDATE SET
                            failures = CASE WHEN buyer_sign_in_throttle.failures + 1 >= :max THEN 0
                                            ELSE buyer_sign_in_throttle.failures + 1 END,
                            locked_until = CASE WHEN buyer_sign_in_throttle.failures + 1 >= :max THEN CAST(:lock AS timestamptz)
                                                ELSE buyer_sign_in_throttle.locked_until END,
                            last_failed_at = :now
                        """)
                .param("h", emailHash).param("max", max).param("lock", Timestamp.from(lockUntil))
                .param("now", Timestamp.from(now)).update();
    }

    void reset(byte[] emailHash) {
        jdbc.sql("DELETE FROM buyer_sign_in_throttle WHERE email_hash = :h").param("h", emailHash).update();
    }
}
