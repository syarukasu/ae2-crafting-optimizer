package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.config.Actionable;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.runtime.ledger.CompositeListingFixture;
import com.syaru.ae2craftingoptimizer.runtime.ledger.GridTickFixture;
import com.syaru.ae2craftingoptimizer.runtime.ledger.InfinityData;
import com.syaru.ae2craftingoptimizer.runtime.ledger.PreferredStorage;
import com.syaru.ae2craftingoptimizer.runtime.ledger.StoreOwners;
import com.syaru.ae2craftingoptimizer.v3.config.AcoFlags;
import com.syaru.ae2craftingoptimizer.v3.core.Diag;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

/**
 * M3: the network ledger against AE2's own {@code updateCachedStacks} on the same mounts, update by
 * update: published values, watcher notifications (count, value, phase), no full listing of an
 * unchanged infinity cell while external mounts are polled, exact sums across Long.MAX_VALUE checked
 * by the independent BigInteger reconciliation, immediate resync on cell swaps, and the O(1)
 * {@code isPreferredStorageFor}. Runs with {@code -Daco.diag=true}.
 */
public final class FlatNetworkLedgerFixture {
    private static final BigInteger LONG_MAX = LedgerWorld.LONG_MAX;

    private FlatNetworkLedgerFixture() {
    }

    public static void main(String[] args) throws ReflectiveOperationException {
        check(AcoFlags.ENABLE_DIAG, "run with -Daco.diag=true");
        randomizedAgainstAe2();
        longMaxCrossing();
        cellSwapResyncsImmediately();
        preferredStorageWithoutSimulate();
        saturatedInfinityWakesWaiters();
        everyKeyCachedBeforeAnyNotice();
        mergedGridTakesTheCellOver();
        GridTickFixture.runAll();
        CompositeListingFixture.runAll();
        check(Diag.get(Diag.Counter.LEDGER_RECONCILE_ERRORS) == 0, "AE2 listing reconcile errors");
        long bigErrors = Diag.get(Diag.Counter.LEDGER_BIGINT_ERRORS);
        check(bigErrors == 0, "BigInteger truth errors");
        staleCacheIsDetected();
        System.out.println("M3 FlatNetworkLedger fixture passed (reconcile errors 0, BigInteger truth errors 0"
                + " outside the deliberate stale-cache probe)");
    }

    /**
     * Review item 2: as AE2's {@code updateCachedStacks}, the whole cached inventory is up to date before the first
     * watcher hears of an update: a level emitter with a fuzzy card (or no filter) reads the whole inventory on its
     * first notification of a tick and ignores the rest.
     */
    private static void everyKeyCachedBeforeAnyNotice() throws ReflectiveOperationException {
        LedgerWorld world = new LedgerWorld();
        LedgerWorld.Basic basic = new LedgerWorld.Basic();
        AEKey first = new FixtureSupport.Key("notice-a");
        AEKey second = new FixtureSupport.Key("notice-b");
        AEKey third = new FixtureSupport.Key("notice-c");
        basic.insert(first, 5, Actionable.MODULATE, null);
        basic.insert(second, 6, Actionable.MODULATE, null);
        basic.insert(third, 7, Actionable.MODULATE, null);
        world.network.mount(0, basic);
        world.step();
        basic.insert(first, 4, Actionable.MODULATE, null);
        basic.extract(second, 6, Actionable.MODULATE, null);
        basic.insert(third, 1, Actionable.MODULATE, null);
        world.host.atFirstNotice = null;
        world.step();
        check(world.host.events.size() == 3, "each changed key notified once: " + world.host.events);
        check(FixtureSupport.snapshot(world.host.stacks).equals(world.host.atFirstNotice),
                "the cached inventory is complete when the first watcher hears of the update");
        System.out.println("  every key cached before the first notification, as AE2's updateCachedStacks");
    }

    /**
     * Review item 4: a cell whose grid AE2 merged into another (or dropped) is owned by a binding whose ledger is never
     * updated again. The grid that mounts the cell now takes it over once that ledger missed a tick, and reads it from
     * its journal again instead of listing it in full every update.
     */
    private static void mergedGridTakesTheCellOver() throws ReflectiveOperationException {
        LedgerWorld old = new LedgerWorld();
        LedgerWorld merged = new LedgerWorld();
        LedgerWorld.Basic basic = new LedgerWorld.Basic();
        AEKey key = new FixtureSupport.Key("merged");
        basic.insert(key, 3, Actionable.MODULATE, null);
        old.network.mount(0, basic);
        old.step();
        old.network.unmount(basic);
        merged.network.mount(0, basic);
        for (int i = 0; i < 4; i++) {
            merged.step();
        }
        long scans = Diag.get(Diag.Counter.LEDGER_FULL_CELL_SCANS);
        long journals = Diag.get(Diag.Counter.LEDGER_DIRTY_KEYS);
        basic.insert(key, 2, Actionable.MODULATE, null);
        merged.step();
        merged.step();
        check(merged.host.stacks.get(key) == 5, "the merged grid publishes the cell");
        check(Diag.get(Diag.Counter.LEDGER_FULL_CELL_SCANS) == scans, "no full listing once the cell is taken over");
        check(Diag.get(Diag.Counter.LEDGER_DIRTY_KEYS) > journals, "the change is read from the cell's journal");
        StoreOwners.clear();
        System.out.println("  a cell of a merged grid: taken over by the grid that mounts it, read from its journal");
    }

    private static void randomizedAgainstAe2() throws ReflectiveOperationException {
        LedgerWorld world = new LedgerWorld();
        LedgerWorld.Registry registry = new LedgerWorld.Registry();
        LedgerWorld.Infinity first = new LedgerWorld.Infinity(registry);
        LedgerWorld.Infinity second = new LedgerWorld.Infinity(registry);
        LedgerWorld.Basic basic = new LedgerWorld.Basic();
        LedgerWorld.Bus bus = new LedgerWorld.Bus();
        List<AEKey> keys = new ArrayList<>();
        for (int i = 0; i < 24; i++) {
            keys.add(new FixtureSupport.Key("r" + i));
        }
        first.insert(keys.get(0), 10, Actionable.MODULATE, null);
        world.network.mount(0, first);
        world.network.mount(5, second);
        world.network.mount(3, basic);
        world.network.mount(10, bus);
        world.step();
        long scansBefore = Diag.get(Diag.Counter.LEDGER_FULL_CELL_SCANS);
        int[] listingsBefore = {first.listings, second.listings};
        int[] swaps = new int[2];
        Random random = new Random(42);
        for (int step = 0; step < 900; step++) {
            AEKey key = keys.get(random.nextInt(keys.size()));
            long amount = 1 + random.nextInt(1000);
            int target = random.nextInt(4);
            if (target < 2) {
                LedgerWorld.Infinity cell = target == 0 ? first : second;
                Object before = cell.aco$storeIdentity();
                mutateInfinity(random, cell, key, amount);
                swaps[target] += cell.aco$storeIdentity() == before ? 0 : 1;
            } else if (target == 2) {
                mutateBasic(random, basic, key, amount);
            } else {
                bus.rows.addTo(key, random.nextBoolean() ? amount : -Math.min(amount, bus.rows.getLong(key)));
                if (bus.rows.getLong(key) == 0) {
                    bus.rows.removeLong(key);
                }
            }
            world.step();
        }
        long passes = 901;
        long reconcileListings = passes / 100;
        check(first.listings - listingsBefore[0] == swaps[0] + reconcileListings,
                "infinity A was listed only for store swaps and diagnostics: " + first.listings);
        check(second.listings - listingsBefore[1] == swaps[1] + reconcileListings,
                "infinity B was listed only for store swaps and diagnostics: " + second.listings);
        long scans = Diag.get(Diag.Counter.LEDGER_FULL_CELL_SCANS) - scansBefore;
        check(scans == swaps[0] + swaps[1], "full scans " + scans + " == store swaps " + (swaps[0] + swaps[1]));
        check(Diag.get(Diag.Counter.LEDGER_POLLED_MOUNTS) >= passes, "the external mount was polled every update");
        check(Diag.get(Diag.Counter.LEDGER_BIGINT_ERRORS) == 0, "BigInteger truth errors");
        System.out.println("  randomized: 900 updates equal to AE2, infinity store swaps " + swaps[0] + "+" + swaps[1]
                + ", full infinity scans outside swaps 0");
    }

    private static void mutateInfinity(Random random, LedgerWorld.Infinity cell, AEKey key, long amount) {
        if (random.nextInt(40) == 0) {
            for (AEKey stored : new ArrayList<>(cell.aco$uncachedRows().keySet())) {
                cell.extract(stored, Long.MAX_VALUE, Actionable.MODULATE, null);
            }
        } else if (random.nextInt(3) == 0) {
            cell.extract(key, amount, Actionable.MODULATE, null);
        } else {
            cell.insert(key, amount, Actionable.MODULATE, null);
        }
    }

    private static void mutateBasic(Random random, LedgerWorld.Basic cell, AEKey key, long amount) {
        if (random.nextBoolean()) {
            cell.extract(key, amount, Actionable.MODULATE, null);
        } else {
            cell.insert(key, amount, Actionable.MODULATE, null);
        }
    }

    /**
     * Regression of #262: an infinity row beyond {@code Long.MAX_VALUE} that grows leaves the published
     * value saturated (AE2 posts no watcher update), yet the storage version moves, so a task waiting for
     * materials at the old version wakes; an idle update leaves the version alone (no polling).
     */
    public static void saturatedInfinityWakesWaiters() throws ReflectiveOperationException {
        LedgerWorld world = new LedgerWorld();
        LedgerWorld.Infinity cell = new LedgerWorld.Infinity(new LedgerWorld.Registry());
        AEKey key = new FixtureSupport.Key("saturated");
        world.network.mount(0, cell);
        cell.insertBig(key, LONG_MAX.add(BigInteger.valueOf(1000)));
        world.step();
        world.step();
        check(world.host.stacks.get(key) == Long.MAX_VALUE, "published saturated");
        long before = world.ledger.version();
        world.step();
        check(world.ledger.version() == before, "an idle update leaves the version alone");
        com.syaru.ae2craftingoptimizer.v3.job.TaskState waiting =
                new com.syaru.ae2craftingoptimizer.v3.job.TaskState(0, BigInteger.TEN);
        waiting.markBlockedAtVersions(1, before);
        cell.insertBig(key, BigInteger.valueOf(5000));
        world.step();
        check(world.host.events.isEmpty() && world.host.stacks.get(key) == Long.MAX_VALUE,
                "still saturated: no watcher update, as AE2");
        long after = world.ledger.version();
        check(after != before && !waiting.isBlockedAt(1, after), "the truth moved: the waiting task wakes");
        cell.extract(key, 3000, Actionable.MODULATE, null);
        world.step();
        check(world.ledger.version() != after, "a saturated decrease moves it too");
        System.out.println("  saturated infinity: version moves with the BigInteger truth, not the clamped long");
    }

    private static void longMaxCrossing() throws ReflectiveOperationException {
        LedgerWorld world = new LedgerWorld();
        LedgerWorld.Registry registry = new LedgerWorld.Registry();
        LedgerWorld.Infinity cell = new LedgerWorld.Infinity(registry);
        LedgerWorld.Bus bus = new LedgerWorld.Bus();
        LedgerWorld.Bus left = new LedgerWorld.Bus();
        LedgerWorld.Bus right = new LedgerWorld.Bus();
        AEKey crossing = new FixtureSupport.Key("crossing");
        AEKey huge = new FixtureSupport.Key("huge");
        AEKey wrap = new FixtureSupport.Key("wrap");
        world.network.mount(10, bus);
        world.network.mount(0, cell);
        world.network.mount(7, left);
        world.network.mount(6, right);
        bus.rows.put(crossing, 5);
        cell.insertBig(crossing, LONG_MAX.subtract(BigInteger.valueOf(10)));
        world.step();
        cell.insert(crossing, 20, Actionable.MODULATE, null);
        world.step();
        check(world.host.stacks.get(crossing) == Long.MAX_VALUE, "cell beyond 64 bits plus a bus: saturated");
        cell.extract(crossing, 30, Actionable.MODULATE, null);
        world.step();
        check(world.host.stacks.get(crossing) == Long.MAX_VALUE - 15, "back below: exact again");
        cell.insertBig(huge, LONG_MAX.multiply(BigInteger.valueOf(3)));
        world.step();
        cell.extract(huge, Long.MAX_VALUE, Actionable.MODULATE, null);
        cell.extract(huge, Long.MAX_VALUE, Actionable.MODULATE, null);
        world.step();
        check(world.host.stacks.get(huge) == Long.MAX_VALUE, "exactly Long.MAX_VALUE left");
        cell.extract(huge, 1, Actionable.MODULATE, null);
        world.step();
        check(world.host.stacks.get(huge) == Long.MAX_VALUE - 1, "the excess was tracked exactly");
        left.rows.put(wrap, Long.MAX_VALUE / 2 + 1);
        right.rows.put(wrap, Long.MAX_VALUE / 2 + 1);
        world.step();
        check(world.wrappedKeys > 0, "AE2 wrapped the sum of two buses; the ledger published Long.MAX_VALUE");
        for (int i = 0; i < 100; i++) {
            world.step();
        }
        check(Diag.get(Diag.Counter.LEDGER_BIGINT_ERRORS) == 0, "exact sums across Long.MAX_VALUE");
        System.out.println("  Long.MAX_VALUE crossing: exact BigInteger truth, " + world.wrappedKeys
                + " AE2-wrapped observations saturated");
    }

    private static void cellSwapResyncsImmediately() throws ReflectiveOperationException {
        LedgerWorld world = new LedgerWorld();
        LedgerWorld.Registry registry = new LedgerWorld.Registry();
        LedgerWorld.Infinity old = new LedgerWorld.Infinity(registry);
        LedgerWorld.Infinity fresh = new LedgerWorld.Infinity(registry);
        LedgerWorld.Basic basic = new LedgerWorld.Basic();
        LedgerWorld.Bus bus = new LedgerWorld.Bus();
        AEKey key = new FixtureSupport.Key("swap");
        old.insert(key, 40, Actionable.MODULATE, null);
        fresh.insert(key, 7, Actionable.MODULATE, null);
        basic.insert(key, 3, Actionable.MODULATE, null);
        bus.rows.put(key, 2);
        world.network.mount(0, old);
        world.network.mount(1, basic);
        world.step();
        world.network.unmount(old);
        world.network.mount(0, fresh);
        world.step();
        check(world.host.stacks.get(key) == 10, "the swapped cell is published in the same update");
        world.network.mount(4, bus);
        world.network.mount(4, bus);
        world.network.mount(1, basic);
        world.step();
        check(world.host.stacks.get(key) == 7 + 3 + 3 + 2 + 2, "a mount listed twice counts twice, as in AE2");
        world.network.unmount(bus);
        world.step();
        world.network.unmount(bus);
        world.network.unmount(basic);
        world.step();
        check(world.host.stacks.get(key) == 7 + 3, "duplicates leave one by one");
        fresh.extract(key, 7, Actionable.MODULATE, null);
        world.step();
        fresh.insert(key, 9, Actionable.MODULATE, null);
        world.step();
        check(world.host.stacks.get(key) == 9 + 3, "an emptied and recreated infinity store is rebound");
        System.out.println("  cell swap, remount and duplicate mounts: equal to AE2 in the same update");
    }

    private static void preferredStorageWithoutSimulate() {
        LedgerWorld.Registry registry = new LedgerWorld.Registry();
        LedgerWorld.Infinity cell = new LedgerWorld.Infinity(registry);
        AEKey stored = new FixtureSupport.Key("stored");
        AEKey absent = new FixtureSupport.Key("absent");
        check(PreferredStorage.applies(cell), "infinity cells take the O(1) answer");
        check(!PreferredStorage.applies(new LedgerWorld.Bus()), "other delegates keep AE2's code");
        check(!PreferredStorage.held(cell, stored, null), "an empty cell holds nothing");
        cell.insert(stored, 1, Actionable.MODULATE, null);
        int calls = cell.extractCalls;
        boolean fast = PreferredStorage.held(cell, stored, null);
        boolean slow = cell.extract(stored, 1, Actionable.SIMULATE, null) > 0;
        check(fast && slow, "a stored key is preferred, as the SIMULATE extract says");
        check(!PreferredStorage.held(cell, absent, null)
                && cell.extract(absent, 1, Actionable.SIMULATE, null) == 0, "an absent key is not");
        check(cell.extractCalls == calls + 2, "the O(1) answer never called extract");
        cell.extract(stored, 1, Actionable.MODULATE, null);
        check(!PreferredStorage.held(cell, stored, null), "cleared cell (UUID removed): not preferred");
        System.out.println("  isPreferredStorageFor: same answers without the SIMULATE call");
    }

    /** A storage replaced behind the registry generation must show up as BigInteger truth errors. */
    private static void staleCacheIsDetected() throws ReflectiveOperationException {
        LedgerWorld world = new LedgerWorld();
        LedgerWorld.Registry registry = new LedgerWorld.Registry();
        LedgerWorld.Infinity cell = new LedgerWorld.Infinity(registry);
        AEKey key = new FixtureSupport.Key("stale");
        cell.insert(key, 50, Actionable.MODULATE, null);
        world.network.mount(0, cell);
        world.step();
        long before = Diag.get(Diag.Counter.LEDGER_BIGINT_ERRORS);
        LedgerWorld.Storage replaced = new LedgerWorld.Storage();
        replaced.amounts.put(key, BigInteger.valueOf(51));
        registry.cells.put(cell.uuid, replaced);
        for (int i = 0; i < 100; i++) {
            world.ledger.update(world.host, ++world.tick);
        }
        long detected = Diag.get(Diag.Counter.LEDGER_BIGINT_ERRORS) - before;
        check(detected > 0, "a stale cached storage is caught by the independent reconciliation");
        InfinityData.Stores.bump();
        long settled = Diag.get(Diag.Counter.LEDGER_BIGINT_ERRORS);
        for (int i = 0; i < 100; i++) {
            world.ledger.update(world.host, ++world.tick);
        }
        check(Diag.get(Diag.Counter.LEDGER_BIGINT_ERRORS) == settled, "after the generation bump it is exact again");
        check(world.host.stacks.get(key) == 51, "and publishes the replaced storage");
        System.out.println("  diag probe: a deliberately stale cache produced " + detected + " truth error(s)");
    }
}
