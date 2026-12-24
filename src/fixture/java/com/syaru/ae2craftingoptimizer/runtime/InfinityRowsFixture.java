package com.syaru.ae2craftingoptimizer.runtime;

import com.syaru.ae2craftingoptimizer.runtime.ledger.InfinityData;
import com.syaru.ae2craftingoptimizer.runtime.ledger.InfinityRows;
import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongMaps;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMaps;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import java.lang.management.ManagementFactory;
import java.math.BigInteger;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * The ExtendedAE Plus listing rules ({@link InfinityRows}) and the 1.6.4 split rows ({@link InfinityData}) against
 * the cells' own {@code getAvailableStacks}, transcribed from the 1.5.5 and 1.6.4 sources onto a real AE2
 * {@code KeyCounter}: rows of 0 and below skipped, saturation at {@code Long.MAX_VALUE} (rows beyond 64 bits, sums
 * that overflow, listings already there), negative listings, long and BigInteger rows mixed, a key in both maps; the
 * diagnostics copy holds only rows above 0; {@code listed}, {@code listInto} and {@code holds} allocate nothing.
 */
public final class InfinityRowsFixture {
    private static final BigInteger LONG_MAX = BigInteger.valueOf(Long.MAX_VALUE);
    private static final long[] EDGES = {Long.MIN_VALUE, Long.MIN_VALUE + 1, -(1L << 40), -2, -1, 0, 1, 2, 1L << 40,
        Long.MAX_VALUE - 2, Long.MAX_VALUE - 1, Long.MAX_VALUE};
    private static final BigInteger[] BIG_EDGES = {null, BigInteger.ZERO, BigInteger.ONE.negate(),
        LONG_MAX.negate(), BigInteger.ONE, BigInteger.valueOf(1L << 40), LONG_MAX.subtract(BigInteger.ONE), LONG_MAX,
        LONG_MAX.add(BigInteger.ONE), LONG_MAX.add(BigInteger.TWO), BigInteger.ONE.shiftLeft(64).subtract(BigInteger.ONE),
        BigInteger.ONE.shiftLeft(64), BigInteger.ONE.shiftLeft(64).add(BigInteger.TEN), BigInteger.TEN.pow(30)};

    private InfinityRowsFixture() {
    }

    public static void main(String[] args) {
        longRows();
        bigRows();
        legacyRows();
        splitStorage();
        rowsCopy();
        noAllocation();
        System.out.println("Infinity rows fixture passed (1.5.5 and 1.6.4 listing rules equal to the cells' own"
                + " getAvailableStacks, edges and random rows; rows copy above 0 only; no allocation)");
    }

    /** 1.6.4 {@code longAmounts}: 0 and negative rows leave the listing alone; sums saturate, never wrap. */
    private static void longRows() {
        for (long existing : EDGES) {
            check(InfinityRows.listInto(existing, 0L) == existing, "a row of 0 leaves " + existing);
            check(InfinityRows.listInto(existing, -1L) == existing, "a row of -1 leaves " + existing);
            check(InfinityRows.listInto(existing, Long.MIN_VALUE) == existing, "a row of MIN leaves " + existing);
            for (long row : EDGES) {
                check(InfinityRows.listInto(existing, row) == splitLong(existing, row),
                        "1.6.4 long row " + row + " into " + existing);
            }
        }
        check(InfinityRows.listInto(Long.MAX_VALUE - 1, 2L) == Long.MAX_VALUE, "an overflowing sum saturates");
        check(InfinityRows.listInto(Long.MAX_VALUE, 1L) == Long.MAX_VALUE, "a saturated listing stays");
        check(InfinityRows.listInto(0L, Long.MAX_VALUE) == Long.MAX_VALUE, "a full row lists as it is");
        check(InfinityRows.listInto(-10L, 4L) == -6L, "a negative listing gets the plain sum, as 1.6.4 adds it");
    }

    /** 1.6.4 {@code bigAmounts}: 0 and below skipped; a listing of 0 or more saturates; a negative one sums exactly. */
    private static void bigRows() {
        for (long existing : EDGES) {
            for (BigInteger row : BIG_EDGES) {
                check(InfinityRows.listBigInto(existing, row) == splitBig(existing, row),
                        "1.6.4 big row " + row + " into " + existing);
            }
        }
        Random random = new Random(1655164L);
        for (int i = 0; i < 20_000; i++) {
            long existing = random.nextLong();
            BigInteger row = new BigInteger(1 + random.nextInt(80), random);
            check(InfinityRows.listBigInto(existing, row) == splitBig(existing, row), "random big row " + row + " into "
                    + existing);
            long small = random.nextLong();
            check(InfinityRows.listInto(existing, small) == splitLong(existing, small), "random long row " + small);
        }
    }

    /** 1.5.5 {@code amounts}: the rule as it was, beyond 64 bits saturating, a sum that wraps saturating. */
    private static void legacyRows() {
        Random random = new Random(155L);
        for (long existing : EDGES) {
            for (BigInteger row : BIG_EDGES) {
                check(InfinityRows.listInto(existing, row) == legacy(existing, row), "1.5.5 row " + row + " into "
                        + existing);
            }
        }
        for (int i = 0; i < 20_000; i++) {
            long existing = random.nextLong();
            BigInteger row = new BigInteger(1 + random.nextInt(80), random);
            check(InfinityRows.listInto(existing, row) == legacy(existing, row), "random 1.5.5 row " + row);
        }
        check(InfinityRows.clamp(null) == 0L && InfinityRows.clamp(BigInteger.TEN.negate()) == 0L
                && InfinityRows.clamp(LONG_MAX.add(BigInteger.ONE)) == Long.MAX_VALUE, "1.5.5 clamp");
    }

    /**
     * Whole cells: random split storages (keys in one map, in both, rows of 0 and below the cell never writes) listed
     * by the transcribed 1.6.4 {@code getAvailableStacks} into a counter that already holds rows, against
     * {@link InfinityData#listInto} per key; {@code listed} against an empty counter; {@code holds} and {@code exact}.
     */
    private static void splitStorage() {
        Random random = new Random(164L);
        List<AEKey> keys = List.of(new FixtureSupport.Key("a"), new FixtureSupport.Key("b"), new FixtureSupport.Key("c"),
                new FixtureSupport.Key("d"), new FixtureSupport.Key("e"), new FixtureSupport.Key("f"));
        for (int round = 0; round < 4_000; round++) {
            Object2LongOpenHashMap<AEKey> longs = new Object2LongOpenHashMap<>();
            Object2ObjectOpenHashMap<AEKey, BigInteger> bigs = new Object2ObjectOpenHashMap<>();
            KeyCounter out = new KeyCounter();
            for (AEKey key : keys) {
                fill(random, key, longs, bigs, out);
            }
            KeyCounter before = copy(out);
            listSplit(out, longs, bigs);
            for (AEKey key : keys) {
                check(InfinityData.listInto(before.get(key), longs, bigs, key) == out.get(key), "1.6.4 listing of " + key
                        + " round " + round);
                KeyCounter alone = new KeyCounter();
                listSplit(alone, longs, bigs);
                check(InfinityData.listed(longs, bigs, key) == alone.get(key), "1.6.4 listed " + key);
                check(InfinityData.holds(longs, bigs, key) == (longs.getLong(key) > 0 || positive(bigs.get(key))),
                        "holds as extract(1, SIMULATE) > 0");
                check(InfinityData.exact(longs, bigs, key).equals(exactOf(longs, bigs, key)), "exact " + key);
            }
        }
        AEKey none = new FixtureSupport.Key("none");
        Object2LongOpenHashMap<AEKey> empty = new Object2LongOpenHashMap<>();
        Object2ObjectOpenHashMap<AEKey, BigInteger> noBigs = new Object2ObjectOpenHashMap<>();
        check(!InfinityData.holds(empty, noBigs, none) && InfinityData.exact(empty, noBigs, none).signum() == 0
                && InfinityData.listed(empty, noBigs, none) == 0L, "an absent key holds nothing");
    }

    private static void fill(Random random, AEKey key, Object2LongMap<AEKey> longs,
            Object2ObjectMap<AEKey, BigInteger> bigs, KeyCounter out) {
        int kind = random.nextInt(6);
        if (kind == 1 || kind == 3) {
            longs.put(key, EDGES[random.nextInt(EDGES.length)]);
        }
        if (kind >= 2) {
            BigInteger row = BIG_EDGES[random.nextInt(BIG_EDGES.length)];
            if (row != null) {
                bigs.put(key, row);
            }
        }
        if (random.nextBoolean()) {
            out.add(key, EDGES[random.nextInt(EDGES.length)]);
        }
    }

    /** {@link InfinityData#rows}: rows above 0 only, longs and bigs together, a key in both summed. */
    private static void rowsCopy() {
        AEKey zero = new FixtureSupport.Key("zero");
        AEKey negative = new FixtureSupport.Key("negative");
        AEKey small = new FixtureSupport.Key("small");
        AEKey big = new FixtureSupport.Key("big");
        AEKey both = new FixtureSupport.Key("both");
        AEKey bigZero = new FixtureSupport.Key("big zero");
        AEKey bigNegative = new FixtureSupport.Key("big negative");
        Object2LongOpenHashMap<AEKey> longs = new Object2LongOpenHashMap<>();
        Object2ObjectOpenHashMap<AEKey, BigInteger> bigs = new Object2ObjectOpenHashMap<>();
        longs.put(zero, 0L);
        longs.put(negative, -5L);
        longs.put(small, 7L);
        longs.put(both, Long.MAX_VALUE);
        BigInteger huge = LONG_MAX.add(BigInteger.TEN);
        bigs.put(big, huge);
        bigs.put(both, huge);
        bigs.put(bigZero, BigInteger.ZERO);
        bigs.put(bigNegative, BigInteger.TEN.negate());
        Map<AEKey, BigInteger> rows = InfinityData.rows(longs, bigs);
        check(rows.equals(Map.of(small, BigInteger.valueOf(7L), big, huge, both, huge.add(LONG_MAX))),
                "only rows above 0: " + rows);
        check(InfinityData.rows(new Object2LongOpenHashMap<>(), new Object2ObjectOpenHashMap<>()).isEmpty(),
                "an empty storage copies nothing");
        rows.clear();
        check(longs.size() == 4 && bigs.size() == 4, "the copy is separate from the storage");
    }

    /** {@code listed}, {@code listInto} and {@code holds} over long and big rows: no bytes allocated per call. */
    private static void noAllocation() {
        AEKey[] keys = {new FixtureSupport.Key("long"), new FixtureSupport.Key("big"), new FixtureSupport.Key("absent")};
        Object2LongOpenHashMap<AEKey> longs = new Object2LongOpenHashMap<>();
        Object2ObjectOpenHashMap<AEKey, BigInteger> bigs = new Object2ObjectOpenHashMap<>();
        longs.put(keys[0], 1L << 40);
        bigs.put(keys[1], BigInteger.ONE.shiftLeft(64).subtract(BigInteger.ONE));
        long sink = calls(keys, longs, bigs, 50_000);
        com.sun.management.ThreadMXBean bean = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        long thread = Thread.currentThread().getId();
        long start = bean.getThreadAllocatedBytes(thread);
        sink += calls(keys, longs, bigs, 1_000_000);
        long allocated = bean.getThreadAllocatedBytes(thread) - start;
        check(allocated < 4_096, "3,000,000 lookups allocated " + allocated + " bytes (" + sink + ")");
    }

    private static long calls(AEKey[] keys, Object2LongMap<AEKey> longs, Object2ObjectMap<AEKey, BigInteger> bigs,
            int times) {
        long sink = 0;
        for (int i = 0; i < times; i++) {
            AEKey key = keys[i % keys.length];
            sink += InfinityData.listed(longs, bigs, key);
            sink += InfinityData.listInto(-i, longs, bigs, key);
            sink += InfinityData.holds(longs, bigs, key) ? 1 : 0;
            sink += InfinityRows.listBigInto(-i, bigs.get(key));
        }
        return sink;
    }

    // ---- The cells' own listing, transcribed from the ExtendedAE Plus sources (InfinityBigIntegerCellInventory). ----

    /** 1.6.4 {@code getAvailableStacks}: the long map, then the BigInteger map. */
    private static void listSplit(KeyCounter out, Object2LongMap<AEKey> longAmounts,
            Object2ObjectMap<AEKey, BigInteger> bigAmounts) {
        if (longAmounts.isEmpty() && bigAmounts.isEmpty()) {
            return;
        }
        boolean outputWasEmpty = out.isEmpty();
        for (var entry : Object2LongMaps.fastIterable(longAmounts)) {
            AEKey key = entry.getKey();
            long value = entry.getLongValue();
            if (value <= 0) {
                continue;
            }
            if (outputWasEmpty) {
                out.add(key, value);
                continue;
            }
            long existing = out.get(key);
            if (existing == Long.MAX_VALUE) {
                continue;
            }
            if (existing > Long.MAX_VALUE - value) {
                out.set(key, Long.MAX_VALUE);
            } else {
                out.add(key, value);
            }
        }
        listSplitBig(out, bigAmounts, outputWasEmpty);
    }

    private static void listSplitBig(KeyCounter out, Object2ObjectMap<AEKey, BigInteger> bigAmounts,
            boolean outputWasEmpty) {
        for (var entry : Object2ObjectMaps.fastIterable(bigAmounts)) {
            AEKey key = entry.getKey();
            BigInteger value = entry.getValue();
            if (value == null || value.signum() <= 0) {
                continue;
            }
            if (outputWasEmpty) {
                out.set(key, Long.MAX_VALUE);
                continue;
            }
            long existing = out.get(key);
            if (existing == Long.MAX_VALUE) {
                continue;
            }
            if (existing >= 0) {
                out.set(key, Long.MAX_VALUE);
            } else {
                BigInteger sum = value.add(BigInteger.valueOf(existing));
                out.set(key, sum.compareTo(LONG_MAX) > 0 ? Long.MAX_VALUE : sum.longValue());
            }
        }
    }

    /** One key of {@link #listSplit} with only a long row, on a counter that held {@code existing}. */
    private static long splitLong(long existing, long row) {
        AEKey key = new FixtureSupport.Key("one");
        KeyCounter out = new KeyCounter();
        out.add(new FixtureSupport.Key("other"), 1L);
        out.add(key, existing);
        Object2LongOpenHashMap<AEKey> longs = new Object2LongOpenHashMap<>();
        longs.put(key, row);
        listSplit(out, longs, new Object2ObjectOpenHashMap<>());
        return out.get(key);
    }

    /** One key of {@link #listSplit} with only a BigInteger row, on a counter that held {@code existing}. */
    private static long splitBig(long existing, BigInteger row) {
        AEKey key = new FixtureSupport.Key("one");
        KeyCounter out = new KeyCounter();
        out.add(new FixtureSupport.Key("other"), 1L);
        out.add(key, existing);
        Object2ObjectOpenHashMap<AEKey, BigInteger> bigs = new Object2ObjectOpenHashMap<>();
        if (row != null) {
            bigs.put(key, row);
        }
        listSplit(out, new Object2LongOpenHashMap<>(), bigs);
        return out.get(key);
    }

    /** 1.5.5 {@code getAvailableStacks} for one row ({@code amounts} holds no null value; absent leaves the listing). */
    private static long legacy(long existing, BigInteger amount) {
        if (amount == null) {
            return existing;
        }
        if (amount.compareTo(LONG_MAX) > 0) {
            return Long.MAX_VALUE;
        }
        if (existing == Long.MAX_VALUE) {
            return existing;
        }
        long addAmount = amount.longValue();
        long sum = existing + addAmount;
        if (sum < 0 || sum < existing) {
            return Long.MAX_VALUE;
        }
        return addAmount != 0 ? existing + addAmount : existing;
    }

    private static KeyCounter copy(KeyCounter counter) {
        KeyCounter copy = new KeyCounter();
        copy.addAll(counter);
        return copy;
    }

    private static BigInteger exactOf(Object2LongMap<AEKey> longs, Object2ObjectMap<AEKey, BigInteger> bigs, AEKey key) {
        BigInteger total = BigInteger.ZERO;
        if (longs.getLong(key) > 0) {
            total = total.add(BigInteger.valueOf(longs.getLong(key)));
        }
        return positive(bigs.get(key)) ? total.add(bigs.get(key)) : total;
    }

    private static boolean positive(BigInteger amount) {
        return amount != null && amount.signum() > 0;
    }
}
