package com.syaru.ae2craftingoptimizer.unified;

import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import java.math.BigInteger;

/** {@link NeedBalance} beyond a long: the same balance, every amount exact. */
final class ExactBalance {
    private final BigInteger spareAll;
    private final BigInteger rem;
    private final BigInteger gross;
    private final BigInteger back;
    private final BigInteger net;

    /** What the job holds of the key beyond the other tasks' needs; {@code rem} executions of {@code gross}, {@code back} each. */
    ExactBalance(BigInteger spare, BigInteger rem, long gross, long back) {
        this.spareAll = spare;
        this.rem = rem;
        this.gross = BigInteger.valueOf(gross);
        this.back = BigInteger.valueOf(back);
        this.net = BigInteger.valueOf(Math.max(0L, gross - back));
    }

    long room(long thisCopy) {
        BigInteger ownLater = rem.compareTo(BigInteger.ONE) > 0
                ? rem.subtract(BigInteger.ONE).multiply(net).subtract(back.subtract(gross).max(BigInteger.ZERO))
                : back.negate();
        return clamp(spareAll.subtract(ownLater).subtract(BigInteger.valueOf(thisCopy)));
    }

    long copies(long perCopy, long max) {
        BigInteger each = BigInteger.valueOf(perCopy);
        if (rem.signum() == 0) {
            return Math.min(max, clamp(spareAll) / perCopy);
        }
        BigInteger last = rem.subtract(BigInteger.ONE);
        BigInteger most = BigInteger.valueOf(max).min(last).min(before(each));
        BigInteger whole = spareAll.subtract(rem.multiply(each.subtract(back)));
        boolean all = BigInteger.valueOf(max).compareTo(rem) >= 0 && whole.signum() >= 0;
        return AmountMath.clampToLong(all ? rem : most.max(BigInteger.ZERO));
    }

    private BigInteger before(BigInteger each) {
        BigInteger spare = spareAll.subtract(rem.multiply(net)).subtract(gross.min(back));
        BigInteger more = each.subtract(net).subtract(back);
        if (more.signum() <= 0) {
            return spare.subtract(more).signum() >= 0 ? AmountMath.MAX_LONG_BIG : BigInteger.ZERO;
        }
        return spare.signum() < 0 ? BigInteger.ZERO : spare.divide(more);
    }

    private static long clamp(BigInteger value) {
        return AmountMath.clampToLong(value.max(BigInteger.ZERO));
    }
}
