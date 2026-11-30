package br.com.fasttique.common.util;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.util.Locale;

/**
 * Money helpers. Every monetary value is an integer number of cents; these
 * helpers only exist for presentation and gateway payloads (which require a
 * decimal amount).
 */
public final class MoneyFormat {

    private static final Locale PT_BR = Locale.forLanguageTag("pt-BR");

    private MoneyFormat() {
    }

    public static BigDecimal toDecimal(int cents) {
        return BigDecimal.valueOf(cents).movePointLeft(2).setScale(2, RoundingMode.UNNECESSARY);
    }

    public static int fromDecimal(BigDecimal amount) {
        return amount.movePointRight(2).setScale(0, RoundingMode.HALF_UP).intValueExact();
    }

    public static String formatBRL(int cents) {
        NumberFormat format = NumberFormat.getCurrencyInstance(PT_BR);
        return format.format(toDecimal(cents));
    }
}
