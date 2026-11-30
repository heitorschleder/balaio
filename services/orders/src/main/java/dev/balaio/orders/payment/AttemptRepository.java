package dev.balaio.orders.payment;

import dev.vintem.sdk.model.PaymentMethod;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class AttemptRepository {

    private static final String COLUMNS = """
            id, order_id, client_key, method, amount_minor, pix_expires_in, vintem_payment_id, status, decline_reason,
            pix_copy_paste, pix_expires_at, checks, next_check_at, last_error, created_at, updated_at""";

    /** How long the reconciler leaves an attempt alone after a request started working on it. */
    public static final Duration REQUEST_GRACE = Duration.ofSeconds(30);

    /** Passed to {@link #update} to keep the attempt's current check time. */
    public static final Duration KEEP = Duration.ofMillis(-1);

    private final JdbcClient jdbc;

    public AttemptRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(UUID id, UUID orderId, String clientKey, PaymentMethod method, long amountMinor,
            Integer pixExpiresIn) {
        jdbc.sql("""
                        INSERT INTO payment_attempt (id, order_id, client_key, method, amount_minor, pix_expires_in, status,
                            next_check_at)
                        VALUES (:id, :order, :key, :method, :amount, :pixExpiresIn, 'SUBMITTED', now() + :grace * interval '1 second')
                        """)
                .param("id", id).param("order", orderId).param("key", clientKey).param("method", method.name())
                .param("amount", amountMinor).param("pixExpiresIn", pixExpiresIn)
                .param("grace", REQUEST_GRACE.toSeconds())
                .update();
    }

    public Optional<PaymentAttempt> find(UUID id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM payment_attempt WHERE id = :id").param("id", id)
                .query(PaymentAttempt.class).optional();
    }

    public Optional<PaymentAttempt> findByKey(UUID orderId, String clientKey) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM payment_attempt WHERE order_id = :order AND client_key = :key")
                .param("order", orderId).param("key", clientKey).query(PaymentAttempt.class).optional();
    }

    public Optional<PaymentAttempt> findByVintemPayment(UUID vintemPaymentId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM payment_attempt WHERE vintem_payment_id = :p")
                .param("p", vintemPaymentId).query(PaymentAttempt.class).optional();
    }

    public PaymentAttempt lock(UUID id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM payment_attempt WHERE id = :id FOR UPDATE").param("id", id)
                .query(PaymentAttempt.class).single();
    }

    public List<PaymentAttempt> forOrder(UUID orderId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM payment_attempt WHERE order_id = :order ORDER BY created_at")
                .param("order", orderId).query(PaymentAttempt.class).list();
    }

    /**
     * Records what vintem said about the attempt and when to look at it again. Check times use the
     * database clock, the same one {@link #claimDue} compares against.
     *
     * @param nextCheckIn null for never, or {@link #KEEP} to leave the current schedule
     */
    public void update(UUID id, UUID vintemPaymentId, AttemptStatus status, String declineReason, String pixCopyPaste,
            Instant pixExpiresAt, Duration nextCheckIn) {
        jdbc.sql("""
                        UPDATE payment_attempt SET vintem_payment_id = coalesce(vintem_payment_id, :payment), status = :status,
                            decline_reason = :reason, pix_copy_paste = coalesce(:copyPaste, pix_copy_paste),
                            pix_expires_at = coalesce(:pixExpiresAt, pix_expires_at),
                            next_check_at = CASE WHEN :keep THEN next_check_at
                                                 WHEN CAST(:next AS BIGINT) IS NULL THEN NULL
                                                 ELSE now() + :next * interval '1 millisecond' END,
                            last_error = NULL, updated_at = now()
                        WHERE id = :id
                        """)
                .param("id", id).param("payment", vintemPaymentId).param("status", status.name())
                .param("reason", declineReason).param("copyPaste", pixCopyPaste)
                .param("pixExpiresAt", pixExpiresAt == null ? null : java.sql.Timestamp.from(pixExpiresAt))
                .param("keep", nextCheckIn == KEEP)
                .param("next", nextCheckIn == null || nextCheckIn == KEEP ? null : nextCheckIn.toMillis(), java.sql.Types.BIGINT)
                .update();
    }

    /** A FAILED attempt whose request never reached vintem is retried by the buyer with the same key. */
    public void reopen(UUID id) {
        jdbc.sql("""
                        UPDATE payment_attempt SET status = 'SUBMITTED', decline_reason = NULL, last_error = NULL,
                            next_check_at = now() + :grace * interval '1 second', updated_at = now()
                        WHERE id = :id AND status = 'FAILED' AND vintem_payment_id IS NULL
                        """)
                .param("id", id).param("grace", REQUEST_GRACE.toSeconds()).update();
    }

    /**
     * The buyer is sending this attempt to vintem again: marks it as changed, so a reconciler that read it
     * earlier will not give it up ({@link OrderSaga#fail(UUID, String, Instant)}), and keeps the
     * reconciler away for the request's grace period.
     */
    public void touch(UUID id) {
        jdbc.sql("""
                        UPDATE payment_attempt SET updated_at = clock_timestamp(),
                            next_check_at = now() + :grace * interval '1 second'
                        WHERE id = :id AND status = 'SUBMITTED'
                        """)
                .param("id", id).param("grace", REQUEST_GRACE.toSeconds()).update();
    }

    public void scheduleCheckNow(UUID id) {
        jdbc.sql("UPDATE payment_attempt SET next_check_at = now(), updated_at = now() WHERE id = :id")
                .param("id", id).update();
    }

    public void recordError(UUID id, String error, Duration retryIn) {
        jdbc.sql("""
                        UPDATE payment_attempt SET last_error = :error, next_check_at = now() + :ms * interval '1 millisecond',
                            updated_at = now()
                        WHERE id = :id
                        """)
                .param("id", id).param("error", error).param("ms", retryIn.toMillis()).update();
    }

    /**
     * Leases up to {@code limit} attempts that are due: their next check moves {@code lease} ahead,
     * so another instance or the next pass skips them while this one works.
     */
    public List<PaymentAttempt> claimDue(int limit, Duration lease) {
        return jdbc.sql("""
                        UPDATE payment_attempt SET next_check_at = now() + :lease * interval '1 second', checks = checks + 1
                        WHERE id IN (
                            SELECT id FROM payment_attempt
                            WHERE next_check_at <= now()
                            ORDER BY next_check_at
                            LIMIT :limit
                            FOR UPDATE SKIP LOCKED)
                        RETURNING\s""" + COLUMNS)
                .param("lease", lease.toSeconds()).param("limit", limit)
                .query(PaymentAttempt.class).list();
    }
}
