package io.github.harryhello.creativebackpack.core;

import java.math.BigInteger;

/** A short, non-overstating label for a nonnegative stock count. */
public final class StockCountLabel {
    private static final String[] SUFFIX = {"", "k", "M", "B", "T"};

    private StockCountLabel() {}

    public static String format(BigInteger count) {
        String digits = count.toString();
        if (digits.length() <= 3) return digits;
        int exponent = digits.length() - 1;
        int tier = exponent / 3;
        int wholeDigits = tier < SUFFIX.length ? exponent % 3 + 1 : 1;
        String label = digits.substring(0, wholeDigits);
        char tenth = digits.charAt(wholeDigits);
        if (tenth != '0') label += "." + tenth;
        return label + (tier < SUFFIX.length ? SUFFIX[tier] : "e" + exponent);
    }
}
