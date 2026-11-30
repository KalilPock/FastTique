package br.com.fasttique.common.util;

/**
 * CPF helpers: normalize to digits only and validate the two check digits.
 */
public final class Cpf {

    private Cpf() {
    }

    public static String normalize(String value) {
        if (value == null) {
            return null;
        }
        return value.replaceAll("\\D", "");
    }

    public static boolean isValid(String value) {
        String digits = normalize(value);
        if (digits == null || digits.length() != 11) {
            return false;
        }
        if (digits.chars().distinct().count() == 1) {
            return false;
        }
        int[] numbers = digits.chars().map(character -> character - '0').toArray();
        int first = checkDigit(numbers, 9);
        int second = checkDigit(numbers, 10);
        return first == numbers[9] && second == numbers[10];
    }

    public static String mask(String value) {
        String digits = normalize(value);
        if (digits == null || digits.length() != 11) {
            return null;
        }
        return "***." + digits.substring(3, 6) + "." + digits.substring(6, 9) + "-**";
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
