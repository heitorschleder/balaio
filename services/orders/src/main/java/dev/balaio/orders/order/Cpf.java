package dev.balaio.orders.order;

import java.util.Optional;
import java.util.regex.Pattern;

/** A Brazilian individual taxpayer number (CPF), as it goes on an invoice. */
final class Cpf {

    /** {@code 529.982.247-25} or {@code 52998224725}; the dots and the dash are each optional. */
    private static final Pattern SHAPE = Pattern.compile("\\d{3}\\.?\\d{3}\\.?\\d{3}-?\\d{2}");

    private Cpf() {}

    /**
     * The 11 digits of {@code input}, or empty when it is not a CPF: wrong shape, both check digits must
     * match, and the all-equal sequences (111.111.111-11 and so on) pass the check digits but are not issued.
     */
    static Optional<String> normalize(String input) {
        if (input == null || !SHAPE.matcher(input.strip()).matches()) {
            return Optional.empty();
        }
        String digits = input.strip().replace(".", "").replace("-", "");
        if (digits.chars().distinct().count() == 1) {
            return Optional.empty();
        }
        if (checkDigit(digits, 9) != digits.charAt(9) - '0' || checkDigit(digits, 10) != digits.charAt(10) - '0') {
            return Optional.empty();
        }
        return Optional.of(digits);
    }

    /** The check digit that follows the first {@code length} digits (weights length+1 down to 2, mod 11). */
    private static int checkDigit(String digits, int length) {
        int sum = 0;
        for (int i = 0; i < length; i++) {
            sum += (digits.charAt(i) - '0') * (length + 1 - i);
        }
        int rest = sum % 11;
        return rest < 2 ? 0 : 11 - rest;
    }
}
