package com.syaru.ae2craftingoptimizer.order;

import java.math.BigInteger;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

/**
 * The craft amount field's arithmetic, as ACO 1.x and 2.x had it, without AE2's int or long limit: an
 * optional leading {@code =} (craft only what storage lacks), then an expression of
 * {@link ExpressionEvaluator}. The value is in display units ({@code amountPerUnit} internal units each,
 * 1000 mB per bucket), rounded up to a whole internal amount; a fraction of an item is not an order.
 */
public final class AmountExpression {
    /** The longest text the field takes: every order up to {@code 10^1024} written out, and room to spare. */
    public static final int MAX_CHARACTERS = 4096;

    private AmountExpression() {
    }

    /** The order, a whole amount in {@code (0, 10^1024]}, or null when the text is not one. */
    public static BigInteger parse(String text, DecimalFormat format, int amountPerUnit) {
        if (text == null || text.length() > MAX_CHARACTERS || amountPerUnit <= 0) {
            return null;
        }
        Fraction value = evaluate(text.startsWith("=") ? text.substring(1) : text, format);
        return value == null ? null : amount(value, amountPerUnit);
    }

    private static Fraction evaluate(String text, DecimalFormat format) {
        try {
            return new ExpressionEvaluator(text, format).evaluate();
        } catch (ArithmeticException | IllegalArgumentException outOfRange) {
            return null;
        }
    }

    private static BigInteger amount(Fraction value, int amountPerUnit) {
        if (value.signum() <= 0 || amountPerUnit == 1 && !value.isInteger()) {
            return null;
        }
        BigInteger amount = value.multiply(Fraction.of(BigInteger.valueOf(amountPerUnit))).ceiling();
        return OrderAmounts.isOrder(amount) ? amount : null;
    }

    /** The format AE2's number fields use, with root-locale symbols: for fixtures and the server. */
    public static DecimalFormat rootFormat() {
        DecimalFormat format = new DecimalFormat("#.######", new DecimalFormatSymbols(Locale.ROOT));
        format.setParseBigDecimal(true);
        format.setNegativePrefix("-");
        return format;
    }
}
