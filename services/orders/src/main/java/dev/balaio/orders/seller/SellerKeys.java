package dev.balaio.orders.seller;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.regex.Pattern;

/** The catalog's sandbox seller API keys: {@code bk_test_} plus 32 alphanumerics. */
final class SellerKeys {

    private static final Pattern FORMAT = Pattern.compile("bk_test_[A-Za-z0-9]{32}");

    private SellerKeys() {}

    static boolean looksValid(String key) {
        return key != null && FORMAT.matcher(key).matches();
    }

    /** The cache key: the API key itself never sits in memory longer than the request. */
    static String hash(String key) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by every Java platform", e);
        }
    }
}
