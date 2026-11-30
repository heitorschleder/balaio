package dev.balaio.shipping.courier;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.regex.Pattern;

/**
 * Sandbox courier keys: {@code ck_test_} plus 32 random alphanumerics (about 190 bits). Random keys need
 * no slow password hash; one SHA-256 is stored (same scheme as the catalog's seller keys, ADR 0002).
 */
final class CourierKeys {

    private static final String PREFIX = "ck_test_";
    private static final String ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
    private static final Pattern FORMAT = Pattern.compile("ck_test_[A-Za-z0-9]{32}");
    private static final SecureRandom RANDOM = new SecureRandom();

    private CourierKeys() {}

    static String generate() {
        var key = new StringBuilder(PREFIX);
        for (int i = 0; i < 32; i++) {
            key.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        return key.toString();
    }

    static boolean looksValid(String key) {
        return key != null && FORMAT.matcher(key).matches();
    }

    static String hash(String key) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by every Java platform", e);
        }
    }

    static String hint(String key) {
        return key.substring(key.length() - 4);
    }
}
