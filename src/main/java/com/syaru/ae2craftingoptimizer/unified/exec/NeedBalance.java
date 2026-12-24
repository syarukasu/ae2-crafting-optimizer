package com.syaru.ae2craftingoptimizer.unified.exec;

import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import java.math.BigInteger;

/**
 * One key's balance for a copy of the pattern being chosen: what the job holds ({@code S}) against what the other
 * tasks need ({@code O}, {@link KeyNeeds#others}) and what the pattern's own task needs after this copy. The task
 * has {@code R} executions left; one takes {@code G} of the key in its reserving slots and gives {@code B} back,
 * so its executions after this one need {@code (R - 1) * N + M} (net {@code N = max(0, G - B)}, the most one takes
 * beyond what comes back before the next, {@code M = min(G, B)}), less what this copy gives back. A copy may take
 * {@code S - O - ownLater - thisCopy} more; {@code c} copies of {@code m} each leave the needs whole while
 * {@code S - O - need(R - c) - c * (m - B) >= 0}. Exact ({@link Exact}) from a quarter of the long range on,
 * so the long path never wraps.
 */
final class NeedBalance {
    /** The largest amount the long path takes: four of them sum within a long. */
    static final long LIMIT = Long.MAX_VALUE / 4;
    private long held;
    private long others;
    private long rem;
    private long gross;
    private long back;
    /** The same balance beyond a long, or null. */
    private Exact exact;

    /**
     * The pattern being chosen ({@code own}, null when it is none of the job's) and its take of key {@code id} in the
     * slots that take it alone: a slot of its own that could take something else reserves nothing of the copies.
     */
    void own(PatternNeeds own, int id) {
        rem = own == null ? 0L : own.task().remainingClamped();
        gross = own == null ? 0L : own.gross(id, true);
        back = own == null ? 0L : own.back(id);
    }

    /**
     * What the job holds of key {@code id} and what the other tasks need of it: whether the balance must be exact. The
     * long path adds and subtracts up to four such amounts ({@code held - others - (rem - 1) * net - min(gross, back)},
     * a copy's take besides), so each must stay below a quarter of the long range for none of the sums to wrap.
     */
    boolean held(BigCountTable table, int id, long otherNeeds) {
        held = table.getLongClamped(id);
        others = otherNeeds;
        exact = null;
        return held >= LIMIT || others >= LIMIT || AmountMath.saturatingMultiply(rem, Math.max(gross, back)) >= LIMIT;
    }

    /** The balance beyond a long: what the job holds exactly and what the other tasks need exactly. */
    void exact(BigInteger heldExact, BigInteger othersExact, PatternNeeds own) {
        exact = new Exact(heldExact.subtract(othersExact),
                own == null ? BigInteger.ZERO : own.task().remainingExecutions(), gross, back);
    }

    /** How much more one copy may take, having taken or still to take {@code thisCopy}. */
    long room(long thisCopy) {
        if (exact != null) {
            return exact.room(thisCopy);
        }
        long left = held - others - ownLater();
        return left <= thisCopy ? 0L : left - thisCopy;
    }

    /** What the task's executions after this one need, less what this one gives back; it may be below zero. */
    private long ownLater() {
        long net = Math.max(0L, gross - back);
        return rem > 1L ? (rem - 1L) * net - Math.max(0L, back - gross) : -back;
    }

    /** The copies, at most {@code max}, that each taking {@code perCopy} leave the needs whole. */
    long copies(long perCopy, long max) {
        if (exact != null) {
            return exact.copies(perCopy, max);
        }
        if (rem <= 0L) {
            long left = held - others;
            return left <= 0L ? 0L : Math.min(max, left / perCopy);
        }
        long most = Math.min(Math.min(max, rem - 1L), before(perCopy));
        return max >= rem && held - others >= times(rem, perCopy - back) ? rem : most;
    }

    /** The copies short of the task's last that leave the needs whole: {@code E - c * D >= 0}. */
    private long before(long perCopy) {
        long net = Math.max(0L, gross - back);
        long spare = held - others - rem * net - Math.min(gross, back);
        long more = perCopy - net - back;
        if (more <= 0L) {
            return spare - more >= 0L ? Long.MAX_VALUE : 0L;
        }
        return spare < 0L ? 0L : spare / more;
    }

    /** {@code a * b} for {@code a >= 0}, held at the long range's ends. */
    static long times(long a, long b) {
        long high = Math.multiplyHigh(a, b);
        long low = a * b;
        if (high == 0L && low >= 0L || high == -1L && low < 0L) {
            return low;
        }
        return b < 0L ? Long.MIN_VALUE : Long.MAX_VALUE;
    }

    /** {@link NeedBalance} beyond a long: the same balance, every amount exact. */
    private static final class Exact {
        private final BigInteger spareAll;
        private final BigInteger rem;
        private final BigInteger gross;
        private final BigInteger back;
        private final BigInteger net;

        /** What the job holds of the key beyond the other tasks' needs; {@code rem} executions of {@code gross}, {@code back} each. */
        Exact(BigInteger spare, BigInteger rem, long gross, long back) {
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
}
