package com.syaru.ae2craftingoptimizer.client;

import com.syaru.ae2craftingoptimizer.order.AmountExpression;
import java.math.BigInteger;
import java.text.DecimalFormat;

/** The last text of an exact amount field and its parsed order, so each text is parsed once. */
public final class BigAmountState {
    private String text;
    private int unit;
    private BigInteger amount;

    /** The order {@code current} stands for, in internal units of {@code amountPerUnit} each, or null. */
    BigInteger amount(String current, DecimalFormat format, int amountPerUnit) {
        if (!current.equals(text) || unit != amountPerUnit) {
            text = current;
            unit = amountPerUnit;
            amount = AmountExpression.parse(current, format, amountPerUnit);
        }
        return amount;
    }
}
