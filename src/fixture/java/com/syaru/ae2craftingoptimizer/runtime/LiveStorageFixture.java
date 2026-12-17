package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import appeng.api.config.Actionable;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import appeng.me.storage.NetworkStorage;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Random;
import java.util.TreeMap;
import net.minecraft.network.chat.Component;

/** Live storage queries must observe mutations even within one tick. */
public final class LiveStorageFixture {
    private static final AEKey KEY = new FixtureSupport.Key("A");
    private static final AEKey OTHER = new FixtureSupport.Key("B");

    private LiveStorageFixture() {
    }

    public static void main(String[] args) {
        FixtureSupport.markBootstrapped();
        diffListings();
        compareWithAe2();
        changesDuringExtract();
        System.out.println("Live storage fixture passed (4000 signed diffs, 2000 AE2 comparisons, removal and retry)");
    }

    private static void diffListings() {
        LedgerTotals totals = new LedgerTotals();
        Object2LongOpenHashMap<AEKey> rows = new Object2LongOpenHashMap<>();
        KeyCounter listing = new KeyCounter();
        listing.set(KEY, Long.MIN_VALUE);
        ListingDelta.refresh(listing, rows, totals);
        check(totals.mismatches(Map.of(KEY, BigInteger.valueOf(Long.MIN_VALUE))) == 0, "negative boundary");
        listing.set(KEY, Long.MAX_VALUE);
        ListingDelta.refresh(listing, rows, totals);
        check(totals.mismatches(Map.of(KEY, BigInteger.valueOf(Long.MAX_VALUE))) == 0, "difference beyond a long");
        long version = totals.truthVersion();
        ListingDelta.refresh(listing, rows, totals);
        check(version == totals.truthVersion(), "unchanged listing does not dirty a key");
        listing.set(KEY, 0L);
        listing.set(OTHER, -2L);
        ListingDelta.refresh(listing, rows, totals);
        check(rows.size() == 1 && rows.getLong(OTHER) == -2L && totals.exactClamped(KEY) == 0L, "equal-size replacement");

        Random random = new Random(151203);
        AEKey[] keys = new AEKey[48];
        for (int k = 0; k < keys.length; k++) {
            keys[k] = new FixtureSupport.Key("k" + k);
        }
        Object2LongOpenHashMap<AEKey> second = new Object2LongOpenHashMap<>();
        for (int r = 0; r < 4000; r++) {
            Map<AEKey, BigInteger> truth = new HashMap<>();
            for (var table : List.of(rows, second)) {
                var next = new KeyCounter();
                for (AEKey k : keys) {
                    long v = switch (random.nextInt(8)) {
                        case 0 -> Long.MAX_VALUE;
                        case 1 -> Long.MIN_VALUE;
                        case 2, 3 -> random.nextLong();
                        default -> 0L;
                    };
                    if (v != 0L || random.nextBoolean()) {
                        next.set(k, v);
                    }
                    truth.merge(k, BigInteger.valueOf(v), BigInteger::add);
                }
                ListingDelta.refresh(next, table, totals);
                check(table.equals(FixtureSupport.snapshot(next)), "all rows exact at " + r);
            }
            check(totals.mismatches(truth) == 0, "independent signed sums at " + r);
        }
    }

    private static void compareWithAe2() {
        NetworkStorage reference = new NetworkStorage();
        NavigableMap<Integer, List<MEStorage>> priorities = new TreeMap<>(Comparator.reverseOrder());
        List<String> trace = new ArrayList<>();
        List<Endpoint> cells = new ArrayList<>();
        Random random = new Random(9981);
        for (int i = 0; i < 14; i++) {
            int priority = random.nextInt(7) - 3;
            var cell = new Endpoint(i, trace);
            cells.add(cell);
            for (int n = 0; n < (i % 3 == 0 ? 2 : 1); n++) {
                reference.mount(priority, cell);
                priorities.computeIfAbsent(priority, k -> new ArrayList<>()).add(cell);
            }
        }
        ExtractionOrder order = new ExtractionOrder(priorities, ignored -> false);
        for (int i = 0; i < 2000; i++) {
            for (Endpoint cell : cells) {
                cell.limit = random.nextInt(15);
            }
            Actionable mode = i % 2 == 0 ? Actionable.SIMULATE : Actionable.MODULATE;
            AEKey key = i % 3 == 0 ? OTHER : KEY;
            long ask = i % 7 == 0 ? Long.MAX_VALUE : random.nextInt(180);
            trace.clear();
            long expected = reference.extract(key, ask, mode, null);
            List<String> control = List.copyOf(trace);
            trace.clear();
            long actual = order.extract(key, ask, mode, null);
            check(actual == expected && trace.equals(control), "AE2 call order and mode at " + i);
        }
    }

    private static void changesDuringExtract() {
        var trace = new ArrayList<String>();
        var first = new Endpoint(1, trace);
        var last = new Endpoint(2, trace);
        first.limit = 1;
        last.limit = 5;
        NavigableMap<Integer, List<MEStorage>> table = new TreeMap<>();
        table.put(2, List.of(first));
        table.put(1, List.of(last));
        boolean[] removing = {false};
        first.sideEffect = () -> removing[0] = true;
        ExtractionOrder order = new ExtractionOrder(table, s -> s == last && removing[0]);
        check(order.extract(KEY, 9, Actionable.MODULATE, null) == 1L, "queued removal checked live");
        first.sideEffect = () -> { throw new IllegalStateException("test"); };
        try {
            order.extract(KEY, 9, Actionable.MODULATE, null);
            throw new AssertionError("provider exception hidden");
        } catch (IllegalStateException expected) {
            check("test".equals(expected.getMessage()), "original exception");
        }
        removing[0] = false;
        first.sideEffect = null;
        check(order.extract(KEY, 9, Actionable.SIMULATE, null) == 6L, "retry sees live state");
    }

    private static final class Endpoint implements MEStorage {
        final int index;
        final List<String> trace;
        int limit;
        Runnable sideEffect;

        Endpoint(int index, List<String> trace) {
            this.index = index;
            this.trace = trace;
        }

        @Override
        public long extract(AEKey key, long amount, Actionable mode, IActionSource source) {
            if (sideEffect != null) {
                sideEffect.run();
            }
            trace.add(index + " " + amount + " " + mode);
            return key == KEY ? Math.min(amount, limit) : 0;
        }

        @Override
        public Component getDescription() {
            return Component.literal("test");
        }
    }
}
