package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import appeng.api.config.Actionable;
import appeng.api.config.IncludeExclude;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.storage.MEStorage;
import appeng.me.storage.DelegatingMEInventory;
import appeng.me.storage.MEInventoryHandler;
import appeng.util.prioritylist.IPartitionList;
import com.syaru.ae2craftingoptimizer.api.DelegateView;
import com.syaru.ae2craftingoptimizer.api.FilterView;
import com.syaru.ae2craftingoptimizer.mixin.AEItemKeyFuzzyMaxCacheMixin;
import com.syaru.ae2craftingoptimizer.unified.AcoV5;
import com.syaru.ae2craftingoptimizer.unified.SubmitProbe;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.IntSupplier;
import jp.main.taikun.insaneae.provider.InsanePatternProviderLogic;
import net.oktawia.crazyae2addons.tracking.TrackingMEStorage;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The three tick-cost fixes of the 1,200 t Spark profile, each without less work per tick:
 *
 * <ul>
 * <li>{@code AEItemKey.getFuzzySearchMaxValue} runs the item's own {@code getMaxDamage} once per key; every
 * later call answers the same value from the cache (the handlers called in the order Mixin weaves them).</li>
 * <li>The ledger sees through Crazy AE2 Addons' tracking wrapper, several wrappers deep, to a tracked cell; and a
 * storage bus mount that shows a storage subnet made of tracked cells is listed again exactly at the updates
 * where a subnet cell, store or mount changed, and at periodic resyncs. Every update is compared with AE2's own
 * {@code updateCachedStacks} over the same live mounts (values and watcher notifications), the BigInteger
 * truth and AE2 reconciliation stay at 0 errors, and a change is published in the update that follows it.</li>
 * <li>{@code StandardSubmit} (and {@code OwnJobs.adopt}, which calls it) runs jobs of InsaneAE's pattern
 * provider and of providers an add-on claims through contract 3 on the v3 engine.</li>
 * </ul>
 *
 * <p>Runs with {@code -Daco.diag=true}.</p>
 */
public final class TickCostFixture {
    private TickCostFixture() {
    }

    public static void main(String[] args) throws ReflectiveOperationException {
        check(AcoFlags.ENABLE_DIAG, "run with -Daco.diag=true");
        fuzzyMaxIsComputedOnce();
        trackingWrappersUnwrapToTheCell();
        trackedFilteredSubnet();
        subnetIsListedOnlyWhenItChanged();
        subnetAgainstAe2Randomized();
        subnetFallsBackToListing();
        activeSubnetIsNeverListed();
        standardSubmitTakesInsaneAndSpiProviders();
        check(Diag.get(Diag.Counter.LEDGER_RECONCILE_ERRORS) == 0, "AE2 listing reconcile errors");
        check(Diag.get(Diag.Counter.LEDGER_BIGINT_ERRORS) == 0, "BigInteger truth errors");
        System.out.println("Tick cost fixture passed (reconcile errors 0, BigInteger truth errors 0)");
    }

    // --- 1. AEItemKey fuzzy bound cache -------------------------------------------------------------

    private static void fuzzyMaxIsComputedOnce() throws ReflectiveOperationException {
        Method head = AEItemKeyFuzzyMaxCacheMixin.class.getDeclaredMethod("aco$cachedFuzzyMax",
                CallbackInfoReturnable.class);
        Method store = AEItemKeyFuzzyMaxCacheMixin.class.getDeclaredMethod("aco$storeFuzzyMax",
                CallbackInfoReturnable.class);
        head.setAccessible(true);
        store.setAccessible(true);
        for (int bound : new int[] {1561, 0, -1}) {
            AEItemKeyFuzzyMaxCacheMixin key = new AEItemKeyFuzzyMaxCacheMixin() { };
            int[] computed = {0};
            IntSupplier original = () -> {
                computed[0]++;
                return bound;
            };
            for (int call = 0; call < 1000; call++) {
                check(fuzzyMax(key, head, store, original) == bound, "the cached bound is AE2's own: " + bound);
            }
            check(computed[0] == 1, "getMaxDamage ran once for 1000 lookups of one key: " + computed[0]);
        }
        AEItemKeyFuzzyMaxCacheMixin first = new AEItemKeyFuzzyMaxCacheMixin() { };
        AEItemKeyFuzzyMaxCacheMixin second = new AEItemKeyFuzzyMaxCacheMixin() { };
        check(fuzzyMax(first, head, store, () -> 7) == 7 && fuzzyMax(second, head, store, () -> 9) == 9,
                "each key caches its own bound");
        System.out.println("  AEItemKey: fuzzy bound computed once per key (positive, 0 and -1 bounds)");
    }

    /** {@code getFuzzySearchMaxValue} as woven: the HEAD handler may answer; else AE2's body, then RETURN. */
    private static int fuzzyMax(AEItemKeyFuzzyMaxCacheMixin key, Method head, Method store, IntSupplier original)
            throws ReflectiveOperationException {
        CallbackInfoReturnable<Integer> atHead = new CallbackInfoReturnable<>("getFuzzySearchMaxValue", true);
        head.invoke(key, atHead);
        if (atHead.isCancelled()) {
            return atHead.getReturnValue();
        }
        CallbackInfoReturnable<Integer> atReturn =
                new CallbackInfoReturnable<>("getFuzzySearchMaxValue", false, original.getAsInt());
        store.invoke(key, atReturn);
        return atReturn.getReturnValueI();
    }

    // --- 2. Tracking wrappers and storage subnets ---------------------------------------------------

    private static void trackingWrappersUnwrapToTheCell() throws ReflectiveOperationException {
        LedgerWorld.Basic cell = new LedgerWorld.Basic();
        MEStorage wrapped = new TrackingMEStorage(new TrackingMEStorage(new TrackingMEStorage(cell)));
        check(CellBinding.unwrap(wrapped) == cell && CellBinding.trackedCell(wrapped) == cell,
                "three tracking wrappers deep, the ledger reaches the cell");
        TrackingMEStorage empty = new TrackingMEStorage(null);
        check(CellBinding.unwrap(empty) == empty && CellBinding.trackedCell(empty) == null,
                "a wrapper without a delegate stays the mount");
        Field busName = CellBinding.class.getDeclaredField("STORAGE_BUS_HANDLER");
        busName.setAccessible(true);
        check(Class.forName((String) busName.get(null)).getSuperclass() == MEInventoryHandler.class,
                "the storage bus handler named is AE2's MEInventoryHandler subclass");
        MEStorage opaque = new DelegatingMEInventory(cell);
        check(CellBinding.trackedCell(new TrackingMEStorage(opaque)) == null,
                "a wrapper the ledger cannot see through (no view) stops the unwrap");
        LedgerWorld world = new LedgerWorld();
        AEKey key = new FixtureSupport.Key("wrapped");
        cell.insert(key, 40, Actionable.MODULATE, null);
        world.network.mount(0, wrapped);
        world.step();
        long polled = Diag.get(Diag.Counter.LEDGER_POLLED_MOUNTS);
        long skips = Diag.get(Diag.Counter.LEDGER_CELL_SKIPS);
        long dirty = Diag.get(Diag.Counter.LEDGER_DIRTY_KEYS);
        world.step();
        cell.insert(key, 2, Actionable.MODULATE, null);
        world.step();
        cell.extract(key, 30, Actionable.MODULATE, null);
        world.step();
        check(world.host.stacks.get(key) == 12, "published through the wrappers: " + world.host.stacks.get(key));
        check(Diag.get(Diag.Counter.LEDGER_POLLED_MOUNTS) == polled, "the wrapped cell is never polled");
        check(Diag.get(Diag.Counter.LEDGER_CELL_SKIPS) - skips == 1, "the unchanged update costs O(1)");
        check(Diag.get(Diag.Counter.LEDGER_DIRTY_KEYS) - dirty == 2, "the changed updates read the journal");
        System.out.println("  tracking wrappers: 3 deep to the cell, journal reads, AE2-equal values");
    }

    private static void trackedFilteredSubnet() throws ReflectiveOperationException {
        LedgerWorld world = new LedgerWorld();
        LedgerWorld.Network subnet = new LedgerWorld.Network();
        LedgerWorld.Basic cell = new LedgerWorld.Basic();
        AEKey visible = new FixtureSupport.Key("visible");
        AEKey hidden = new FixtureSupport.Key("hidden");
        cell.insert(visible, 10, Actionable.MODULATE, null);
        cell.insert(hidden, 20, Actionable.MODULATE, null);
        subnet.mount(0, new TrackingMEStorage(cell));
        ListingHandler handler = new ListingHandler(subnet);
        var partition = IPartitionList.builder();
        partition.add(visible);
        handler.setPartitionList(partition.build());
        handler.setExtractFiltering(true, true);
        var outer = new TrackingMEStorage(new TrackingMEStorage(handler));
        world.network.mount(0, outer);
        world.step();

        Counts count = new Counts();
        world.step();
        cell.insert(visible, 3, Actionable.MODULATE, null);
        cell.insert(hidden, 5, Actionable.MODULATE, null);
        world.step();
        check(count.skips() == 1 && count.journals() == 1 && count.polled() == 0,
                "tracking and a filtering handler still use the subnet journal");
        check(world.host.stacks.get(visible) == 13 && world.host.stacks.get(hidden) == 0,
                "the journal applies the handler's real extraction predicate");

        Counts reconfigure = new Counts();
        handler.setWhitelist(IncludeExclude.BLACKLIST);
        world.step();
        check(world.host.stacks.get(visible) == 0 && world.host.stacks.get(hidden) == 25,
                "an unchanged row enters or leaves on a partition mode change");
        handler.setAllowExtraction(false);
        world.step();
        check(world.host.stacks.isEmpty() && reconfigure.polled() == 2,
                "an extraction permission change rebuilds exactly once");
        handler.setAllowExtraction(true);
        world.step();
        world.network.unmount(outer);
        world.step();
        check(world.host.stacks.isEmpty(), "unmount withdraws the original wrapper's contribution");
    }

    /** Calls AE2's real listing and canExtract, with the view that ACO weaves into a handler in-game. */
    private static final class ListingHandler extends MEInventoryHandler implements FilterView, DelegateView {
        private long version;
        private boolean filters;

        ListingHandler(MEStorage storage) {
            super(storage);
        }

        @Override
        public void setExtractFiltering(boolean onExtract, boolean onListing) {
            super.setExtractFiltering(onExtract, onListing);
            filters = onListing;
            version++;
        }

        @Override
        public void setPartitionList(IPartitionList partition) {
            super.setPartitionList(partition);
            version++;
        }

        @Override
        public void setWhitelist(IncludeExclude mode) {
            super.setWhitelist(mode);
            version++;
        }

        @Override
        public void setAllowExtraction(boolean allowed) {
            super.setAllowExtraction(allowed);
            version++;
        }

        @Override
        public MEStorage aco$delegate() {
            return getDelegate();
        }

        @Override
        public boolean aco$filtersListing() {
            return filters;
        }

        @Override
        public boolean aco$canWatchListing() {
            return true;
        }

        @Override
        public long aco$listingVersion() {
            return version;
        }

        @Override
        public boolean aco$allowsListedKey(AEKey key) {
            return canExtract(key);
        }
    }

    /** One storage subnet (infinity and basic cell) behind two tracking wrappers on the grid under test. */
    private static final class Subnet {
        final LedgerWorld world = new LedgerWorld();
        final LedgerWorld.Network network = new LedgerWorld.Network();
        final LedgerWorld.Registry registry = new LedgerWorld.Registry();
        final LedgerWorld.Infinity infinity = new LedgerWorld.Infinity(registry);
        final LedgerWorld.Basic basic = new LedgerWorld.Basic();
        final LedgerWorld.Basic local = new LedgerWorld.Basic();
        final AEKey a = new FixtureSupport.Key("sub_a");
        final AEKey b = new FixtureSupport.Key("sub_b");
        /** Infinity stores replaced by a mutation (the cell emptied or created its storage). */
        int swaps;

        Subnet() throws ReflectiveOperationException {
            infinity.insert(a, 100, Actionable.MODULATE, null);
            basic.insert(b, 7, Actionable.MODULATE, null);
            network.mount(0, infinity);
            network.mount(1, basic);
            world.network.mount(0, new TrackingMEStorage(new TrackingMEStorage(network)));
            world.network.mount(2, local);
            world.step();
        }
    }

    /** Diag counts of polled subnet listings, subnet skips and periodic resyncs, from a starting point. */
    private static final class Counts {
        private final long polled = Diag.get(Diag.Counter.LEDGER_POLLED_MOUNTS);
        private final long skips = Diag.get(Diag.Counter.LEDGER_SUBNET_SKIPS);
        private final long resyncs = Diag.get(Diag.Counter.LEDGER_PERIODIC_RESYNCS);
        private final long journals = Diag.get(Diag.Counter.LEDGER_SUBNET_JOURNALS);
        private final long keys = Diag.get(Diag.Counter.LEDGER_SUBNET_KEYS);

        long polled() {
            return Diag.get(Diag.Counter.LEDGER_POLLED_MOUNTS) - polled;
        }

        long skips() {
            return Diag.get(Diag.Counter.LEDGER_SUBNET_SKIPS) - skips;
        }

        long resyncs() {
            return Diag.get(Diag.Counter.LEDGER_PERIODIC_RESYNCS) - resyncs;
        }

        long journals() {
            return Diag.get(Diag.Counter.LEDGER_SUBNET_JOURNALS) - journals;
        }

        long keys() {
            return Diag.get(Diag.Counter.LEDGER_SUBNET_KEYS) - keys;
        }
    }

    private static void subnetIsListedOnlyWhenItChanged() throws ReflectiveOperationException {
        Subnet sub = new Subnet();
        AEKey a = sub.a;
        Counts idle = new Counts();
        for (int step = 0; step < 250; step++) {
            sub.world.step();
        }
        check(idle.polled() == idle.resyncs() && idle.skips() == 250 - idle.resyncs(),
                "an unchanged subnet is listed only at resyncs: " + idle.polled() + " / " + idle.resyncs());
        Counts change = new Counts();
        sub.infinity.insert(a, 5, Actionable.MODULATE, null);
        sub.world.step();
        check(sub.world.host.stacks.get(a) == 105, "a subnet insert is published in the next update");
        sub.basic.extract(sub.b, 7, Actionable.MODULATE, null);
        sub.world.step();
        sub.infinity.insertBig(a, LedgerWorld.LONG_MAX);
        sub.world.step();
        check(sub.world.host.stacks.get(a) == Long.MAX_VALUE, "a subnet row beyond 2^63 - 1 is saturated as AE2's");
        LedgerWorld.Basic added = new LedgerWorld.Basic();
        AEKey c = new FixtureSupport.Key("sub_c");
        added.insert(c, 3, Actionable.MODULATE, null);
        sub.network.mount(4, added);
        sub.world.step();
        check(sub.world.host.stacks.get(c) == 3, "a cell mounted in the subnet counts");
        sub.network.unmount(added);
        sub.world.step();
        check(change.journals() == 3 && change.polled() == 2 && change.skips() == 0,
                "cell changes are applied from the journals, the 2 mount table changes listed the subnet");
        Object store = sub.infinity.aco$storeIdentity();
        sub.infinity.extract(a, Long.MAX_VALUE, Actionable.MODULATE, null);
        sub.infinity.extract(a, Long.MAX_VALUE, Actionable.MODULATE, null);
        Counts swap = new Counts();
        sub.world.step();
        check(sub.infinity.aco$storeIdentity() != store && swap.polled() == 1, "a store swap is listed at once");
        System.out.println("  subnet: " + idle.skips() + "/250 idle updates skipped, changes and beyond 2^63 - 1"
                + " from the journals, mounts and store swaps listed in the next update");
    }

    private static void subnetAgainstAe2Randomized() throws ReflectiveOperationException {
        Subnet sub = new Subnet();
        List<AEKey> keys = new ArrayList<>();
        for (int i = 0; i < 16; i++) {
            keys.add(new FixtureSupport.Key("rs" + i));
        }
        Random random = new Random(1200);
        Counts counts = new Counts();
        int changed = 0;
        for (int step = 0; step < 1200; step++) {
            changed += mutate(random, sub, keys.get(random.nextInt(keys.size()))) ? 1 : 0;
            sub.world.step();
        }
        long relisted = counts.polled();
        check(relisted <= sub.swaps + counts.resyncs(),
                "only store swaps and resyncs listed the subnet: " + relisted + " > " + sub.swaps);
        check(counts.skips() + counts.journals() == 1200 - relisted, "every other update skipped or read journals");
        check(counts.skips() >= 400, "unchanged updates were skipped: " + counts.skips());
        System.out.println("  subnet randomized: 1200 updates equal to AE2, " + changed + " subnet changes, "
                + counts.journals() + " from journals, " + counts.skips() + " skipped, " + relisted + " listed");
    }

    /** One random action of a tick; true when it may have changed what the subnet lists. */
    private static boolean mutate(Random random, Subnet sub, AEKey key) {
        int action = random.nextInt(10);
        long amount = 1 + random.nextInt(500);
        Object store = sub.infinity.aco$storeIdentity();
        if (action < 2) {
            sub.infinity.insert(key, amount, Actionable.MODULATE, null);
        } else if (action == 2) {
            sub.infinity.extract(key, amount, Actionable.MODULATE, null);
        } else if (action == 3) {
            sub.basic.insert(key, amount, Actionable.MODULATE, null);
        } else if (action == 4) {
            sub.basic.extract(key, amount, Actionable.MODULATE, null);
        } else if (action == 5) {
            sub.infinity.extract(key, amount, Actionable.SIMULATE, null);
            sub.local.insert(key, amount, Actionable.MODULATE, null);
            return false;
        }
        sub.swaps += store == sub.infinity.aco$storeIdentity() ? 0 : 1;
        return action < 5;
    }

    private static void subnetFallsBackToListing() throws ReflectiveOperationException {
        Subnet sub = new Subnet();
        LedgerWorld.Bus bus = new LedgerWorld.Bus();
        AEKey busKey = new FixtureSupport.Key("sub_bus");
        sub.network.mount(3, bus);
        sub.world.step();
        Counts withBus = new Counts();
        for (int step = 0; step < 20; step++) {
            bus.rows.put(busKey, step + 1L);
            sub.world.step();
        }
        check(withBus.skips() == 0 && withBus.polled() == 20, "a subnet with a storage bus is listed every update");
        check(sub.world.host.stacks.get(busKey) == 20, "the subnet bus is published at once");
        sub.network.unmount(bus);
        sub.world.step();
        Counts after = new Counts();
        sub.world.step();
        check(after.skips() == 1, "once the bus left, unchanged updates are skipped again");
        LedgerWorld world = new LedgerWorld();
        world.network.mount(0, new DelegatingMEInventory(sub.network));
        world.step();
        Counts opaque = new Counts();
        for (int step = 0; step < 10; step++) {
            world.step();
        }
        check(opaque.skips() == 0 && opaque.polled() == 10, "behind an opaque wrapper the subnet is always listed");
        System.out.println("  subnet fallbacks: storage bus in the subnet and opaque wrappers listed every update");
    }

    /**
     * A storage subnet with I/O at every tick, read by two ledgers at once: its own grid's (each cell bound by
     * the journal) and the main grid's storage bus mount ({@link SubnetWatch}). Both are compared with AE2's own
     * update of their grid at every update; the cells move between and around the two updates in random order,
     * a cell is mounted twice, and an infinity row passes 2^63 - 1. Between two periodic resyncs of the main grid the subnet
     * is never listed (every update reads the journals), and the resync is its only listing.
     */
    private static void activeSubnetIsNeverListed() throws ReflectiveOperationException {
        LedgerWorld main = new LedgerWorld();
        LedgerWorld subnet = new LedgerWorld();
        LedgerWorld.Registry registry = new LedgerWorld.Registry();
        LedgerWorld.Infinity infinity = new LedgerWorld.Infinity(registry);
        LedgerWorld.Basic basic = new LedgerWorld.Basic();
        LedgerWorld.Basic twice = new LedgerWorld.Basic();
        List<AEKey> keys = new ArrayList<>();
        for (int i = 0; i < 24; i++) {
            keys.add(new FixtureSupport.Key("active" + i));
        }
        AEKey anchor = keys.remove(0);
        infinity.insert(anchor, 1, Actionable.MODULATE, null);
        subnet.network.mount(0, infinity);
        subnet.network.mount(1, basic);
        subnet.network.mount(2, twice);
        subnet.network.mount(3, twice);
        main.network.mount(0, new TrackingMEStorage(new TrackingMEStorage(subnet.network)));
        subnet.step();
        main.step();
        check(infinity.state.readers() == 2 && basic.state.readers() == 2,
                "the subnet's ledger and the main grid's watch each read the cells' journals");
        Random random = new Random(6056L);
        Counts counts = new Counts();
        for (int step = 1; step < AcoFlags.RESYNC_TICKS; step++) {
            ioTick(random, keys, anchor, infinity, basic, twice);
            boolean subnetFirst = random.nextBoolean();
            if (subnetFirst) {
                subnet.step();
            }
            ioTick(random, keys, anchor, infinity, basic, twice);
            main.step();
            if (!subnetFirst) {
                subnet.step();
            }
        }
        long updates = AcoFlags.RESYNC_TICKS - 1L;
        check(counts.polled() == 0, "the active subnet was listed " + counts.polled() + " times between resyncs");
        check(counts.journals() == updates && counts.skips() == 0, "every update read the journals: " + counts.journals());
        ioTick(random, keys, anchor, infinity, basic, twice);
        main.step();
        subnet.step();
        check(counts.polled() == 1, "the periodic resync is the subnet's only listing");
        check(Diag.get(Diag.Counter.LEDGER_RECONCILE_ERRORS) == 0, "AE2 listing reconcile errors");
        System.out.println("  active subnet: " + (updates + 1) + " updates with I/O every tick equal to AE2 on both"
                + " grids, " + counts.keys() + " journal keys, listed only at the periodic resync");
    }

    /**
     * I/O on the subnet cells, ending with an insert, so that every call moves something. The infinity cell's
     * anchor key (the first) is never extracted, so its store stays; it alone grows past 2^63 - 1 now and then.
     */
    private static void ioTick(Random random, List<AEKey> keys, AEKey anchor, LedgerWorld.Infinity infinity,
            LedgerWorld.Basic basic, LedgerWorld.Basic twice) {
        for (int i = random.nextInt(4); i >= 0; i--) {
            AEKey key = keys.get(random.nextInt(keys.size()));
            long amount = 1 + random.nextInt(900);
            switch (i == 0 ? 3 + random.nextInt(4) : random.nextInt(7)) {
                case 0 -> infinity.extract(key, amount, Actionable.MODULATE, null);
                case 1 -> basic.extract(key, amount, Actionable.MODULATE, null);
                case 2 -> twice.extract(key, amount, Actionable.MODULATE, null);
                case 3 -> basic.insert(key, amount, Actionable.MODULATE, null);
                case 4 -> twice.insert(key, amount, Actionable.MODULATE, null);
                case 5 -> {
                    boolean huge = random.nextInt(30) == 0;
                    infinity.insertBig(huge ? anchor : key, huge ? LedgerWorld.LONG_MAX : BigInteger.valueOf(amount));
                }
                default -> infinity.insert(key, amount, Actionable.MODULATE, null);
            }
        }
    }

    // --- 3. StandardSubmit providers ------------------------------------------------------------------

    private static void standardSubmitTakesInsaneAndSpiProviders() {
        AEKey out = new BigWorld.Key("std_out", BigWorld.ITEMS, null, 0, 0);
        AEKey in = new BigWorld.Key("std_in", BigWorld.ITEMS, null, 0, 0);
        BigWorld.Input input = new BigWorld.Input(new GenericStack[] {new GenericStack(in, 1)}, 1, null, false);
        BigWorld.Pattern pattern = new BigWorld.Pattern("std", new GenericStack[] {new GenericStack(out, 1)},
                new BigWorld.Input[] {input});
        check(SubmitProbe.standard(new InsanePatternProviderLogic(), pattern), "InsaneAE's provider runs on v3");
        ICraftingProvider foreign = BigWorld.proxy(ICraftingProvider.class, (method, arguments) -> null);
        check(!SubmitProbe.standard(foreign, pattern), "an unknown provider without an adapter stays on the logic");
        AcoV5.registerBatchTarget(new FakeBatchTarget("std_spi", 1, 64));
        check(SubmitProbe.standard(foreign, pattern), "a provider claimed through contract 3 runs on v3");
        check(!SubmitProbe.standard(foreign, null), "an adapter that does not support the pattern claims nothing");
        System.out.println("  standard submit: InsaneAE and contract 3 providers accepted, others left to the logic");
    }
}
