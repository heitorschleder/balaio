package dev.balaio.orders.buyer;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Buyer session tokens ({@code bs_}) and support passes ({@code sp_}): 32 random bytes, base64url. Only their
 * sha256 is stored.
 */
public final class BuyerTokens {

    public static final String SESSION_PREFIX = "bs_";
    public static final String PASS_PREFIX = "sp_";
    private static final Pattern SHAPE = Pattern.compile("(bs|sp)_[A-Za-z0-9_-]{43}");
    private static final SecureRandom RANDOM = new SecureRandom();

    private BuyerTokens() {}

    static String session() {
        return SESSION_PREFIX + random();
    }

    static String pass() {
        return PASS_PREFIX + random();
    }

    static boolean looksLike(String prefix, String token) {
        return token != null && token.startsWith(prefix) && SHAPE.matcher(token).matches();
    }

    /** The form an email is stored and compared in. */
    static String normalizeEmail(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }

    public static byte[] hash(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String random() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
