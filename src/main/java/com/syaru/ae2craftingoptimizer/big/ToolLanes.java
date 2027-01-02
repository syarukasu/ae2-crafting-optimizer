package com.syaru.ae2craftingoptimizer.big;

import java.math.BigInteger;

/**
 * How many tools a slot holds for its units, when a craft takes {@code lanes} of them at once (the slot's multiplier)
 * and each lasts {@code lasts} crafts: every craft holds {@code lanes} tools, and a tool the craft leaves worn goes on
 * in the next craft, so each lane wears its own tools. Units are counted craft by craft: {@code units} of them are
 * {@code units / lanes} whole crafts and the first lanes of one more. However the job hands the tools out among the lanes,
 * that many are enough: the crafts use no tool twice, and a lane's tools break only after as many crafts as they last.
 */
final class ToolLanes {
    private ToolLanes() {
    }

    /** The tools for {@code units} units of a slot of {@code lanes} lanes, one lasting {@code lasts} crafts. */
    static BigInteger tools(BigInteger units, long lanes, long lasts) {
        BigInteger width = BigInteger.valueOf(Math.max(1L, lanes));
        BigInteger each = BigInteger.valueOf(lasts);
        BigInteger[] crafts = units.divideAndRemainder(width);
        BigInteger longer = crafts[1].multiply(Exact.ceilDiv(crafts[0].add(BigInteger.ONE), each));
        return longer.add(width.subtract(crafts[1]).multiply(Exact.ceilDiv(crafts[0], each)));
    }

    /** The units {@code held} tools meet in a slot of {@code lanes} lanes, one lasting {@code lasts} crafts. */
    static BigInteger units(BigInteger held, long lanes, long lasts) {
        BigInteger width = BigInteger.valueOf(Math.max(1L, lanes));
        BigInteger[] each = held.divideAndRemainder(width);
        return each[0].multiply(width).multiply(BigInteger.valueOf(lasts)).add(each[1]);
    }
}
