package com.syaru.ae2craftingoptimizer.v3.fixture;

import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.core.BigCounts;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;

/**
 * Verifies Small-Int optimization, 64-bit promotion/demotion, {@code 10^1024} ceiling,
 * NBT byte round-trip, and TZCNT dirty bit draining.
 */
public final class BigCountTableFixture {

    private BigCountTableFixture() {
    }

    public static void main(final String[] args) {
        runAll();
        System.out.println("BigCountTableFixture: PASS");
    }

    public static void runAll() {
        testLongPromotionAndDemotion();
        testMax1024BoundaryAndReject();
        testNbtByteRoundTrip();
        testDirtyBitsTzcntOrder();
    }

    private static void testLongPromotionAndDemotion() {
        final BigCountTable table = new BigCountTable();
        table.addLong(7, Long.MAX_VALUE);
        FixtureAssert.check(!table.isOverflow(7), "Long.MAX_VALUE stays in small lane");
        FixtureAssert.checkEquals(Long.MAX_VALUE, table.getLongClamped(7), "clamped exact");

        table.addLong(7, 1L);
        FixtureAssert.check(table.isOverflow(7), "Long.MAX_VALUE + 1 promotes to overflow");
        FixtureAssert.checkEquals(Long.MAX_VALUE, table.getLongClamped(7), "clamped at MAX_VALUE");
        FixtureAssert.checkEquals(
                BigInteger.valueOf(Long.MAX_VALUE).add(BigInteger.ONE),
                table.getBig(7),
                "exact BigInteger promoted value");

        FixtureAssert.check(table.trySubLong(7, 1L), "decrement back to Long.MAX_VALUE");
        FixtureAssert.check(!table.isOverflow(7), "demotes back to small lane");
        FixtureAssert.checkEquals(Long.MAX_VALUE, table.getLongClamped(7), "demoted exact value");
    }

    private static void testMax1024BoundaryAndReject() {
        final BigCountTable table = new BigCountTable();
        table.addBig(1, AmountMath.MAX_AMOUNT);
        FixtureAssert.checkEquals(AmountMath.MAX_AMOUNT, table.getBig(1), "exact 10^1024 stored");
        FixtureAssert.checkEquals(Long.MAX_VALUE, table.getLongClamped(1), "10^1024 clamps to long");

        FixtureAssert.checkThrows(
                ArithmeticException.class,
                () -> table.addLong(1, 1L),
                "10^1024 + 1 must be rejected");
        FixtureAssert.checkThrows(
                ArithmeticException.class,
                () -> table.addBig(2, AmountMath.MAX_AMOUNT.add(BigInteger.ONE)),
                "direct >10^1024 must be rejected");
    }

    private static void testNbtByteRoundTrip() {
        final BigCountTable source = new BigCountTable();
        final BigInteger huge = BigInteger.TEN.pow(900).add(BigInteger.valueOf(42L));
        source.addBig(3, huge);
        source.addLong(4, 123456L);

        final byte[] encodedHuge = BigCounts.encodeOverflowBytes(source, 3);
        final byte[] encodedSmall = BigCounts.encodeOverflowBytes(source, 4);
        FixtureAssert.check(encodedHuge.length > 0, "overflow slot encodes bytes");
        FixtureAssert.check(encodedSmall.length == 0, "small slot omits bytes");

        final BigCountTable restored = new BigCountTable();
        BigCounts.restoreSlot(restored, 3, 0L, encodedHuge);
        BigCounts.restoreSlot(restored, 4, source.getLongClamped(4), encodedSmall);
        FixtureAssert.checkEquals(huge, restored.getBig(3), "huge value round-tripped");
        FixtureAssert.checkEquals(123456L, restored.getLongClamped(4), "small value round-tripped");
    }

    private static void testDirtyBitsTzcntOrder() {
        final BigCountTable table = new BigCountTable();
        table.addLong(130, 5L);
        table.addLong(0, 1L);
        table.addLong(63, 2L);
        table.addLong(64, 3L);

        final List<Integer> drained = new ArrayList<>();
        final int count = table.drainDirty(drained::add);
        FixtureAssert.checkEquals(4, count, "4 dirty keys drained");
        FixtureAssert.checkEquals(List.of(0, 63, 64, 130), drained, "ascending TZCNT order");
        FixtureAssert.checkEquals(0, table.drainDirty(id -> { }), "second drain empty");
    }
}
