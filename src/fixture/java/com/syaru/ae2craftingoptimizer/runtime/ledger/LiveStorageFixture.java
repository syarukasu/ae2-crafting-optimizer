package com.syaru.ae2craftingoptimizer.runtime.ledger;

import com.syaru.ae2craftingoptimizer.runtime.FixtureSupport;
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
import java.util.function.Consumer;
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
        mountChangesAroundExtract();
        System.out.println("Live storage fixture passed (4000 signed diffs, 2000 AE2 comparisons, removal and retry,"
                + " mount changes around an extraction)");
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

    /**
     * 3.0.3 audit: the extraction order is rebuilt after every mount and unmount, AE2's own and the queued ones AE2
     * applies once an extraction ends ({@code flushQueuedOperations} calls {@code mount} and {@code unmount}, where the
     * order is forgotten), so no mount is skipped: one mounted and one unmounted during an extraction, a priority
     * change, and the mount added back. {@link OrderedNetwork} does what {@code NetworkExtractionMixin} does in-game;
     * every extraction equals AE2's own {@code NetworkStorage} in amount and in the calls made to each storage.
     */
    private static void mountChangesAroundExtract() {
        List<String> trace = new ArrayList<>();
        NetworkStorage reference = new NetworkStorage();
        OrderedNetwork ours = new OrderedNetwork();
        Endpoint high = new Endpoint(1, trace);
        Endpoint low = new Endpoint(2, trace);
        Endpoint added = new Endpoint(3, trace);
        high.limit = 2;
        low.limit = 4;
        added.limit = 8;
        both(reference, ours, network -> network.mount(5, high));
        both(reference, ours, network -> network.mount(1, low));
        compare(reference, ours, trace, 3, "before any change");
        high.onExtract = network -> {
            network.mount(9, added);
            network.unmount(low);
        };
        compare(reference, ours, trace, 20, "a mount and an unmount queued during the extraction");
        high.onExtract = null;
        compare(reference, ours, trace, 20, "the queued mount and unmount applied after it");
        both(reference, ours, network -> network.unmount(high));
        both(reference, ours, network -> network.mount(-3, high));
        compare(reference, ours, trace, 20, "a priority change");
        both(reference, ours, network -> network.mount(1, low));
        compare(reference, ours, trace, 30, "the unmounted storage mounted again");
        System.out.println("  mount changes around an extraction: queued and direct, equal to AE2");
    }

    private static void both(NetworkStorage reference, OrderedNetwork ours, Consumer<NetworkStorage> change) {
        change.accept(reference);
        change.accept(ours);
    }

    private static void compare(NetworkStorage reference, OrderedNetwork ours, List<String> trace, long ask,
            String label) {
        trace.clear();
        Endpoint.current = reference;
        long expected = reference.extract(KEY, ask, Actionable.SIMULATE, null);
        List<String> control = List.copyOf(trace);
        trace.clear();
        Endpoint.current = ours;
        long actual = ours.extract(KEY, ask, Actionable.SIMULATE, null);
        check(ours.ordered && actual == expected && trace.equals(control), label + ": " + actual + " " + trace
                + " vs AE2's " + expected + " " + control);
    }

    /** AE2's network storage with {@code NetworkExtractionMixin}'s behaviour: the cached extraction order. */
    private static final class OrderedNetwork extends NetworkStorage {
        private ExtractionOrder order;
        boolean ordered;

        @Override
        public void mount(int priority, MEStorage inventory) {
            super.mount(priority, inventory);
            order = null;
        }

        @Override
        public void unmount(MEStorage inventory) {
            super.unmount(inventory);
            order = null;
        }

        @Override
        public long extract(AEKey what, long amount, Actionable mode, IActionSource source) {
            try {
                return ordered(what, amount, mode, source);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        }

        private long ordered(AEKey what, long amount, Actionable mode, IActionSource source)
                throws ReflectiveOperationException {
            ordered = !(Boolean) field("mountsInUse").get(this);
            if (!ordered) {
                return super.extract(what, amount, mode, source);
            }
            if (order == null) {
                order = new ExtractionOrder(groups(), this::queued);
            }
            field("mountsInUse").setBoolean(this, true);
            long extracted;
            try {
                extracted = order.extract(what, amount, mode, source);
            } finally {
                field("mountsInUse").setBoolean(this, false);
            }
            call("flushQueuedOperations").invoke(this);
            return extracted;
        }

        /** AE2's priority groups as they stand, in AE2's extraction order (highest key first). */
        private NavigableMap<Integer, List<MEStorage>> groups() throws ReflectiveOperationException {
            NavigableMap<?, ?> live = (NavigableMap<?, ?>) field("priorityInventory").get(this);
            NavigableMap<Integer, List<MEStorage>> groups = new TreeMap<>();
            int rank = live.size();
            for (Object group : live.descendingMap().values()) {
                List<MEStorage> storages = new ArrayList<>();
                for (Object storage : (List<?>) group) {
                    storages.add((MEStorage) storage);
                }
                groups.put(rank--, storages);
            }
            return groups;
        }

        private boolean queued(MEStorage storage) {
            try {
                return (Boolean) call("isQueuedForRemoval", MEStorage.class).invoke(this, storage);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        }

        private static java.lang.reflect.Field field(String name) throws ReflectiveOperationException {
            java.lang.reflect.Field field = NetworkStorage.class.getDeclaredField(name);
            field.setAccessible(true);
            return field;
        }

        private static java.lang.reflect.Method call(String name, Class<?>... types) throws ReflectiveOperationException {
            java.lang.reflect.Method method = NetworkStorage.class.getDeclaredMethod(name, types);
            method.setAccessible(true);
            return method;
        }
    }

    private static final class Endpoint implements MEStorage {
        final int index;
        final List<String> trace;
        /** The network an extraction runs on, for {@link #onExtract}. */
        static NetworkStorage current;
        int limit;
        Runnable sideEffect;
        Consumer<NetworkStorage> onExtract;

        Endpoint(int index, List<String> trace) {
            this.index = index;
            this.trace = trace;
        }

        @Override
        public long extract(AEKey key, long amount, Actionable mode, IActionSource source) {
            if (sideEffect != null) {
                sideEffect.run();
            }
            if (onExtract != null) {
                onExtract.accept(current);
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
