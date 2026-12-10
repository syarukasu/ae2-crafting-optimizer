package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import appeng.api.config.Actionable;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.storage.MEStorage;
import appeng.me.storage.DelegatingMEInventory;
import appeng.me.storage.MEInventoryHandler;
import com.syaru.ae2craftingoptimizer.mixin.AEItemKeyFuzzyMaxCacheMixin;
import com.syaru.ae2craftingoptimizer.unified.AcoV5;
import com.syaru.ae2craftingoptimizer.unified.SubmitProbe;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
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
        subnetIsListedOnlyWhenItChanged();
        subnetAgainstAe2Randomized();
        subnetFallsBackToListing();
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

        long polled() {
            return Diag.get(Diag.Counter.LEDGER_POLLED_MOUNTS) - polled;
        }

        long skips() {
            return Diag.get(Diag.Counter.LEDGER_SUBNET_SKIPS) - skips;
        }

        long resyncs() {
            return Diag.get(Diag.Counter.LEDGER_PERIODIC_RESYNCS) - resyncs;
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
        check(change.polled() == 5 && change.skips() == 0, "each of the 5 changed updates listed the subnet once");
        Object store = sub.infinity.aco$storeIdentity();
        sub.infinity.extract(a, Long.MAX_VALUE, Actionable.MODULATE, null);
        sub.infinity.extract(a, Long.MAX_VALUE, Actionable.MODULATE, null);
        Counts swap = new Counts();
        sub.world.step();
        check(sub.infinity.aco$storeIdentity() != store && swap.polled() == 1, "a store swap is listed at once");
        System.out.println("  subnet: " + idle.skips() + "/250 idle updates skipped, changes, beyond 2^63 - 1,"
                + " mounts and store swaps listed in the next update");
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
        check(relisted <= changed + counts.resyncs() && counts.skips() == 1200 - relisted,
                "only changed updates and resyncs listed the subnet: " + relisted + " > " + changed);
        check(counts.skips() >= 400, "unchanged updates were skipped: " + counts.skips());
        System.out.println("  subnet randomized: 1200 updates equal to AE2, " + changed + " subnet changes, "
                + counts.skips() + " listings skipped");
    }

    /** One random action of a tick; true when it may have changed what the subnet lists. */
    private static boolean mutate(Random random, Subnet sub, AEKey key) {
        int action = random.nextInt(10);
        long amount = 1 + random.nextInt(500);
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
