package com.syaru.ae2craftingoptimizer.engine.craftingtable;

import com.syaru.ae2craftingoptimizer.engine.FastCounter;
import java.math.BigInteger;
import java.util.Map;
import java.util.Random;

public final class FastCounterFixture {
    public static void main(String[] args) {
        var maximum = BigInteger.valueOf(Long.MAX_VALUE);
        var minimum = BigInteger.valueOf(Long.MIN_VALUE);
        var counter = new FastCounter();
        counter.add(Long.MAX_VALUE);
        counter.add(1L);
        check(counter, maximum.add(BigInteger.ONE));
        counter.subtract(Long.MIN_VALUE);
        check(counter, BigInteger.ONE.shiftLeft(64));
        counter.add(Long.MIN_VALUE);
        counter.subtract(1L);
        check(counter, maximum);

        var underflow = new FastCounter();
        underflow.add(Long.MIN_VALUE);
        underflow.subtract(1L);
        check(underflow, minimum.subtract(BigInteger.ONE));
        var multiplication = new FastCounter();
        multiplication.add(Long.MIN_VALUE);
        multiplication.multiply(-1L);
        check(multiplication, minimum.negate());
        multiplication.add(underflow);
        check(multiplication, BigInteger.ONE.negate());
        multiplication.add(multiplication);
        check(multiplication, BigInteger.valueOf(-2L));

        var random = new Random(104729L);
        for (int series = 0; series < 512; series++) {
            var running = new FastCounter();
            var expected = BigInteger.ZERO;
            for (int i = 0; i < 128; i++) {
                long delta = i % 4 == 0 ? random.nextLong() : random.nextInt(1024) - 512;
                var value = BigInteger.valueOf(delta);
                switch (i & 3) {
                    case 0 -> { running.add(delta); expected = expected.add(value); }
                    case 1 -> { running.subtract(delta); expected = expected.subtract(value); }
                    case 2 -> { running.add(value); expected = expected.add(value); }
                    case 3 -> { running.multiply(delta); expected = expected.multiply(value); }
                    default -> throw new AssertionError();
                }
                check(running, expected);
            }
        }

        var amounts = new OrderedReceiptAmounts<String>();
        amounts.apply(0, Map.of("iron", maximum), true);
        amounts.apply(1, Map.of("iron", BigInteger.ONE), true);
        amounts.apply(2, Map.of("copper", BigInteger.TWO), true);
        if (!amounts.orderedAmounts().get("iron").equals(maximum.add(BigInteger.ONE))) {
            throw new AssertionError("receipt quantities wrapped");
        }
        amounts.apply(0, Map.of("iron", maximum), false);
        if (!amounts.orderedAmounts().get("iron").equals(BigInteger.ONE)
                || !amounts.orderedAmounts().keySet().iterator().next().equals("iron")) {
            throw new AssertionError("receipt quantity or order changed after removing a contribution");
        }
        System.out.println("FastCounter and ordered receipt amounts fixtures passed");
    }

    private static void check(FastCounter counter, BigInteger expected) {
        if (!counter.value().equals(expected)) {
            throw new AssertionError("expected " + expected + ", got " + counter.value());
        }
    }
}
