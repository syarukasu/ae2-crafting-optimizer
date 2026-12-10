package com.syaru.ae2craftingoptimizer.order;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

/**
 * Text for amounts beyond AE2's long formatting: grouped digits while they fit a line, else a mantissa
 * and a power of ten. The exact digits stay available through {@link #exact} (the clipboard copy).
 */
public final class AmountText {
    /** The most integer digits shown whole on one line. */
    public static final int WHOLE_DIGITS = 36;

    private AmountText() {
    }

    /** Every digit of {@code amount}, without grouping, as typed into the field. */
    public static String exact(BigInteger amount) {
        return amount.toString();
    }

    /** Grouped digits while they fit {@link #WHOLE_DIGITS}, else nine significant digits and a power of ten. */
    public static String readable(BigDecimal amount) {
        return wholeDigits(amount) <= WHOLE_DIGITS ? grouped(amount) : scientific(amount, "0.########E0");
    }

    /** A cell's short form: grouped up to four digits, else three significant digits and a power of ten. */
    public static String compact(BigDecimal amount) {
        return wholeDigits(amount) <= 4 ? grouped(amount) : scientific(amount, "0.##E0");
    }

    /** The number of digits before the decimal point (at least 1). */
    public static int wholeDigits(BigDecimal amount) {
        return Math.max(1, amount.precision() - amount.scale());
    }

    /** {@code amount} internal units as display units ({@code amountPerUnit} each, e.g. 1000 mB a bucket). */
    public static BigDecimal units(BigInteger amount, int amountPerUnit) {
        BigDecimal exact = new BigDecimal(amount);
        return amountPerUnit <= 1 ? exact : exact.divide(BigDecimal.valueOf(amountPerUnit)).stripTrailingZeros();
    }

    private static String grouped(BigDecimal amount) {
        return new DecimalFormat("#,##0.######", DecimalFormatSymbols.getInstance(Locale.ROOT)).format(amount);
    }

    private static String scientific(BigDecimal amount, String pattern) {
        return new DecimalFormat(pattern, DecimalFormatSymbols.getInstance(Locale.ROOT)).format(amount);
    }
}
