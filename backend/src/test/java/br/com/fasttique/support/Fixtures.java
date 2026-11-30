package br.com.fasttique.support;

import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Small, dependency-free helpers shared by backend tests.
 */
public final class Fixtures {

    private Fixtures() {
    }

    public static String uuid() {
        return UUID.randomUUID().toString();
    }

    public static String email() {
        return "buyer-" + UUID.randomUUID().toString().substring(0, 8) + "@exemplo.com";
    }

    public static String accessToken() {
        byte[] bytes = new byte[32];
        ThreadLocalRandom.current().nextBytes(bytes);
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /**
     * Generates a syntactically valid CPF (11 digits, valid check digits).
     */
    public static String cpf() {
        int[] digits = new int[11];
        for (int i = 0; i < 9; i++) {
            digits[i] = ThreadLocalRandom.current().nextInt(10);
        }
        digits[9] = checkDigit(digits, 9);
        digits[10] = checkDigit(digits, 10);

        StringBuilder builder = new StringBuilder(11);
        for (int digit : digits) {
            builder.append(digit);
        }
        return builder.toString();
    }

    private static int checkDigit(int[] digits, int length) {
        int sum = 0;
        for (int i = 0; i < length; i++) {
            sum += digits[i] * (length + 1 - i);
        }
        int remainder = (sum * 10) % 11;
        return remainder == 10 ? 0 : remainder;
    }
}
