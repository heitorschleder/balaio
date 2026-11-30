package dev.balaio.shipping.shipment;

import java.security.SecureRandom;
import java.util.regex.Pattern;

/**
 * Public tracking codes: {@code BL} plus 10 characters from an alphabet without 0/O and 1/I, so a code
 * read aloud or typed from a label is not misread. 32^10 (about 10^15) codes are not guessable by
 * enumeration, which matters because a code is all it takes to follow a package.
 */
public final class TrackingCodes {

    private static final String ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
    private static final Pattern FORMAT = Pattern.compile("BL[2-9A-HJ-NP-Z]{10}");
    private static final SecureRandom RANDOM = new SecureRandom();

    private TrackingCodes() {}

    public static String generate() {
        var code = new StringBuilder("BL");
        for (int i = 0; i < 10; i++) {
            code.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        return code.toString();
    }

    public static boolean looksValid(String code) {
        return code != null && FORMAT.matcher(code).matches();
    }
}
