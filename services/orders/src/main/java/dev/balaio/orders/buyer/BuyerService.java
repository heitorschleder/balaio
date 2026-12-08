package dev.balaio.orders.buyer;

import dev.balaio.orders.error.OrdersException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sandbox buyer accounts (ADR 0019): sign-up, sign-in with a per-email lockout, sessions. As in Vintém's
 * wallet, an unknown email and a wrong password get the same answer, the same lockout and the same BCrypt cost.
 */
@Service
public class BuyerService {

    public record Session(String token, String supportPass, Instant expiresAt, BuyerAccount account) {}

    private sealed interface Outcome {
        record SignedIn(Session session) implements Outcome {}

        record Failed() implements Outcome {}

        record Locked(Duration remaining) implements Outcome {}
    }

    private final BuyerRepository buyers;
    private final BuyerSessionRepository sessions;
    private final BuyerSignInThrottle throttle;
    private final BuyerProperties properties;
    private final BCryptPasswordEncoder passwords;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final String dummyHash;

    BuyerService(BuyerRepository buyers, BuyerSessionRepository sessions, BuyerSignInThrottle throttle,
            BuyerProperties properties, TransactionTemplate tx, Clock clock) {
        this.buyers = buyers;
        this.sessions = sessions;
        this.throttle = throttle;
        this.properties = properties;
        this.passwords = new BCryptPasswordEncoder(properties.bcryptStrength());
        this.tx = tx;
        this.clock = clock;
        this.dummyHash = passwords.encode("no buyer has this password");
    }

    public Session signUp(String name, String email, String password) {
        var account = new BuyerAccount(UUID.randomUUID(), BuyerTokens.normalizeEmail(email), name.strip());
        String hash = passwords.encode(password);
        return tx.execute(status -> {
            if (!buyers.insert(account, hash)) {
                throw OrdersException.emailTaken();
            }
            return open(account);
        });
    }

    public Session signIn(String email, String password) {
        String normalized = BuyerTokens.normalizeEmail(email);
        // The failure count must be committed, so the outcome is decided inside the transaction and thrown after it.
        Outcome outcome = tx.execute(status -> attempt(normalized, password));
        return switch (outcome) {
            case Outcome.SignedIn signedIn -> signedIn.session();
            case Outcome.Failed ignored -> throw OrdersException.invalidCredentials();
            case Outcome.Locked locked -> {
                passwords.matches(password, dummyHash);
                throw OrdersException.tooManyAttempts(locked.remaining());
            }
        };
    }

    /** The token of an {@code Authorization: Bearer ...} header. */
    public static Optional<String> bearer(String header) {
        return Optional.ofNullable(header).filter(h -> h.startsWith("Bearer ")).map(h -> h.substring(7).trim());
    }

    public void signOut(UUID sessionId) {
        sessions.delete(sessionId);
    }

    /** The live session behind a {@code bs_} token; empty for anything else. */
    public Optional<CurrentBuyer> resolve(String sessionToken) {
        if (!BuyerTokens.looksLike(BuyerTokens.SESSION_PREFIX, sessionToken)) {
            return Optional.empty();
        }
        return sessions.bySessionToken(BuyerTokens.hash(sessionToken), clock.instant());
    }

    /** The live session behind an {@code sp_} support pass; empty for anything else. */
    public Optional<CurrentBuyer> resolvePass(String supportPass) {
        if (!BuyerTokens.looksLike(BuyerTokens.PASS_PREFIX, supportPass)) {
            return Optional.empty();
        }
        return sessions.bySupportPass(BuyerTokens.hash(supportPass), clock.instant());
    }

    public Optional<BuyerAccount> account(UUID buyerId) {
        return buyers.find(buyerId);
    }

    private Outcome attempt(String email, String password) {
        byte[] emailHash = BuyerTokens.hash(email);
        Instant now = clock.instant();
        Instant lockedUntil = throttle.lockedUntil(emailHash).orElse(null);
        if (lockedUntil != null && lockedUntil.isAfter(now)) {
            return new Outcome.Locked(Duration.between(now, lockedUntil));
        }
        var credentials = buyers.credentials(email).orElse(null);
        boolean matches = passwords.matches(password, credentials == null ? dummyHash : credentials.passwordHash());
        if (credentials == null || !matches) {
            throttle.recordFailure(emailHash, properties.maxFailedSignIns(), now.plus(properties.lockout()), now);
            return new Outcome.Failed();
        }
        throttle.reset(emailHash);
        return new Outcome.SignedIn(open(credentials.account()));
    }

    private Session open(BuyerAccount account) {
        String token = BuyerTokens.session();
        String pass = BuyerTokens.pass();
        Instant expiresAt = clock.instant().plus(properties.sessionTtl());
        sessions.insert(UUID.randomUUID(), account.id(), BuyerTokens.hash(token), BuyerTokens.hash(pass), expiresAt);
        return new Session(token, pass, expiresAt, account);
    }
}
