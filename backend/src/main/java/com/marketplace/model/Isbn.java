package com.marketplace.model;

import java.util.Locale;
import java.util.Optional;

public final class Isbn {
    private Isbn() {}

    public static Optional<String> normalize(String raw) {
        if (raw == null) return Optional.empty();
        String value = raw.replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT);
        if (value.matches("[0-9]{9}[0-9X]")) {
            int sum = 0;
            for (int i = 0; i < 10; i++) {
                sum += (10 - i) * (value.charAt(i) == 'X' ? 10 : value.charAt(i) - '0');
            }
            if (sum % 11 == 0) {
                String prefix = "978" + value.substring(0, 9);
                return Optional.of(prefix + checkDigit(prefix));
            }
        } else if (value.matches("97[89][0-9]{10}") && checkDigit(value) == value.charAt(12) - '0') {
            return Optional.of(value);
        }
        return Optional.empty();
    }

    private static int checkDigit(String value) {
        int sum = 0;
        for (int i = 0; i < 12; i++) sum += (value.charAt(i) - '0') * (i % 2 == 0 ? 1 : 3);
        return (10 - sum % 10) % 10;
    }
}
