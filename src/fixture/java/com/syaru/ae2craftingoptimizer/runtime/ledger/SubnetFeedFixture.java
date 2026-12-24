package com.syaru.ae2craftingoptimizer.runtime.ledger;

import appeng.api.config.Actionable;
import appeng.api.config.IncludeExclude;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import appeng.me.storage.DelegatingMEInventory;
import appeng.me.storage.MEInventoryHandler;
import appeng.me.storage.NetworkStorage;
import appeng.util.prioritylist.IPartitionList;
import com.syaru.ae2craftingoptimizer.api.DelegateView;
import com.syaru.ae2craftingoptimizer.api.FilterView;
import com.syaru.ae2craftingoptimizer.runtime.FixtureSupport;
import com.syaru.ae2craftingoptimizer.runtime.LedgerWorld;
import com.syaru.ae2craftingoptimizer.v3.config.AcoFlags;
import com.syaru.ae2craftingoptimizer.v3.core.Diag;
import java.lang.reflect.Field;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.minecraft.network.chat.Component;
import net.oktawia.crazyae2addons.tracking.TrackingMEStorage;
import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

/**
 * 3.0.1 pillar 1: a storage bus mount that shows another grid's network storage reads that grid's own ledger
 * ({@link SubnetFeed}) instead of listing it, whatever the other grid mounts (cells, storage buses, further
 * subnets, nothing).
 *
 * <p>Every grid is compared at every step with AE2's own {@code updateCachedStacks} over the same live mounts
 * (values and watcher notifications), and after every step its exact totals are checked against the
 * independent BigInteger truth ({@link LedgerAudit.Truth}) and its cache against a full AE2 listing
 * ({@link LedgerAudit}); both error counts stay 0. Covered: parent before child and child before parent in
 * one cascade, a change made again after the child updated, filters, partitions and extraction changes, mixed
 * and nested subnets, an empty subnet, sums beyond {@code Long.MAX_VALUE} back and forth, two saturated edges,
 * cycles of two and three grids and a hidden one (AE2's own update on the cycle), an exception mid-cascade, a
 * ledger out of use, unmounting, and 32 readers of one subnet.</p>
 *
 * <p>Runs with {@code -Daco.diag=true}.</p>
 */
public final class SubnetFeedFixture {
    private SubnetFeedFixture() {
    }

    public static void main(String[] args) throws ReflectiveOperationException {
        check(AcoFlags.ENABLE_DIAG, "run with -Daco.diag=true");
        filteredSubnetIsFed();
        subnetChangesAreFedInTheSameUpdate();
        pullLeavesNoticesToTheSubnet();
        carriedChangesSurviveZeroAndReset();
        mixedNestedAndEmptySubnets();
        subnetAgainstAe2Randomized();
        saturatedSubnetSums();
        cyclesFallBackToAe2();
        exceptionLeavesNothingBehind();
        unusableAndUnmountedSubnets();
        thirtyTwoReadersStayFed();
        check(Diag.get(Diag.Counter.LEDGER_RECONCILE_ERRORS) == 0, "AE2 listing reconcile errors");
        check(Diag.get(Diag.Counter.LEDGER_BIGINT_ERRORS) == 0, "BigInteger truth errors");
        System.out.println("Subnet feed fixture passed (reconcile errors 0, BigInteger truth errors 0)");
    }

    // --- helpers --------------------------------------------------------------------------------------

    /** One step of each grid in order, each compared with AE2 and audited right after its update. */
    private static void step(LedgerWorld... worlds) throws ReflectiveOperationException {
        for (LedgerWorld world : worlds) {
            world.step();
            LedgerAudit.check(world.host, world.network, world.ledger);
        }
    }

    /** Mounts {@code child}'s network storage on {@code parent} behind two tracking wrappers. */
    private static MEStorage link(LedgerWorld parent, int priority, MEStorage child) {
        MEStorage mount = new TrackingMEStorage(new TrackingMEStorage(child));
        parent.network.mount(priority, mount);
        return mount;
    }

    private static boolean fed(LedgerWorld parent, MEStorage mount) {
        SubnetFeed feed = parent.ledger.feedOf(mount);
        return feed != null && feed.armed();
    }

    /** Diag counts from a starting point. */
    private static final class Counts {
        private final long polled = Diag.get(Diag.Counter.LEDGER_POLLED_MOUNTS);
        private final long skips = Diag.get(Diag.Counter.LEDGER_SUBNET_SKIPS);
        private final long journals = Diag.get(Diag.Counter.LEDGER_SUBNET_JOURNALS);
        private final long seeds = Diag.get(Diag.Counter.LEDGER_SUBNET_SEEDS);
        private final long cycles = Diag.get(Diag.Counter.LEDGER_SUBNET_CYCLES);

        long polled() {
            return Diag.get(Diag.Counter.LEDGER_POLLED_MOUNTS) - polled;
        }

        long skips() {
            return Diag.get(Diag.Counter.LEDGER_SUBNET_SKIPS) - skips;
        }

        long journals() {
            return Diag.get(Diag.Counter.LEDGER_SUBNET_JOURNALS) - journals;
        }

        long seeds() {
            return Diag.get(Diag.Counter.LEDGER_SUBNET_SEEDS) - seeds;
        }

        long cycles() {
            return Diag.get(Diag.Counter.LEDGER_SUBNET_CYCLES) - cycles;
        }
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

    // --- filters --------------------------------------------------------------------------------------

    private static void filteredSubnetIsFed() throws ReflectiveOperationException {
        LedgerWorld parent = new LedgerWorld();
        LedgerWorld child = new LedgerWorld();
        LedgerWorld.Basic cell = new LedgerWorld.Basic();
        AEKey visible = new FixtureSupport.Key("visible");
        AEKey hidden = new FixtureSupport.Key("hidden");
        cell.insert(visible, 10, Actionable.MODULATE, null);
        cell.insert(hidden, 20, Actionable.MODULATE, null);
        child.network.mount(0, new TrackingMEStorage(cell));
        ListingHandler handler = new ListingHandler(child.network);
        var partition = IPartitionList.builder();
        partition.add(visible);
        handler.setPartitionList(partition.build());
        handler.setExtractFiltering(true, true);
        MEStorage outer = link(parent, 0, handler);
        step(child, parent);
        check(fed(parent, outer) && child.ledger.journal().readers() == 1, "the filtered subnet is read from its ledger");

        Counts count = new Counts();
        step(parent);
        cell.insert(visible, 3, Actionable.MODULATE, null);
        cell.insert(hidden, 5, Actionable.MODULATE, null);
        step(parent, child);
        check(count.skips() == 1 && count.journals() == 1 && count.polled() == 0 && count.seeds() == 0,
                "an unchanged update skips, a changed one reads the subnet ledger's journal");
        check(parent.host.stacks.get(visible) == 13 && parent.host.stacks.get(hidden) == 0,
                "the journal applies the handler's real extraction predicate");

        Counts reconfigure = new Counts();
        handler.setWhitelist(IncludeExclude.BLACKLIST);
        step(parent);
        check(parent.host.stacks.get(visible) == 0 && parent.host.stacks.get(hidden) == 25,
                "an unchanged row enters or leaves on a partition mode change");
        handler.setAllowExtraction(false);
        step(parent);
        check(parent.host.stacks.isEmpty() && reconfigure.seeds() == 2 && reconfigure.polled() == 0,
                "each handler change reads the subnet ledger again once, without a listing");
        handler.setAllowExtraction(true);
        step(parent);
        parent.network.unmount(outer);
        step(parent, child);
        check(parent.host.stacks.isEmpty() && child.ledger.journal().readers() == 0,
                "unmount withdraws the contribution and unsubscribes");
        System.out.println("  filters: partition, mode and extraction changes re-read the subnet ledger, never list it");
    }

    // --- update order ---------------------------------------------------------------------------------

    /**
     * Review 8.1 #1: a parent's pull brings the subnet's totals and journal up to date (the parent reads the new truth
     * in the same update) but neither its cached inventory nor its watchers, as AE2's storage bus reads another grid's
     * network storage without touching its cache. The subnet's own next update writes the whole cache, then notifies
     * each change once, present keys before withdrawn ones, exactly as AE2's own update would; a change undone before
     * it is not notified at all; and nothing carried is notified twice.
     */
    private static void pullLeavesNoticesToTheSubnet() throws ReflectiveOperationException {
        LedgerWorld parent = new LedgerWorld();
        LedgerWorld child = new LedgerWorld();
        LedgerWorld.Basic basic = new LedgerWorld.Basic();
        AEKey a = new FixtureSupport.Key("notice_a");
        AEKey b = new FixtureSupport.Key("notice_b");
        AEKey c = new FixtureSupport.Key("notice_c");
        basic.insert(a, 10, Actionable.MODULATE, null);
        basic.insert(b, 4, Actionable.MODULATE, null);
        basic.insert(c, 6, Actionable.MODULATE, null);
        child.network.mount(0, basic);
        link(parent, 0, child.network);
        step(child, parent);

        basic.insert(a, 5, Actionable.MODULATE, null);
        basic.extract(b, 4, Actionable.MODULATE, null);
        basic.insert(c, 1, Actionable.MODULATE, null);
        step(parent);
        check(child.host.sinceCompare.isEmpty(), "a pull notifies nothing on the subnet: " + child.host.sinceCompare);
        check(child.host.stacks.get(a) == 10 && child.host.stacks.get(b) == 4 && child.host.stacks.get(c) == 6,
                "the subnet's cached inventory waits for its own update");
        check(parent.host.stacks.get(a) == 15 && parent.host.stacks.get(b) == 0 && parent.host.stacks.get(c) == 7,
                "the parent reads the subnet's new truth in the same update");
        basic.insert(a, 1, Actionable.MODULATE, null);
        basic.extract(c, 1, Actionable.MODULATE, null);
        step(parent);
        check(child.host.sinceCompare.isEmpty() && parent.host.stacks.get(a) == 16 && parent.host.stacks.get(c) == 6,
                "a second pull in another cascade notifies nothing either");

        child.host.atFirstNotice = null;
        step(child);
        check(child.host.events.equals(List.of(new LedgerWorld.Event(a, 16), new LedgerWorld.Event(b, 0))),
                "the subnet's own update notifies each carried change once, present keys first: " + child.host.events);
        check(child.host.atFirstNotice.get(a) == 16L && !child.host.atFirstNotice.containsKey(b),
                "the whole cached inventory is written before the first notification");
        step(child);
        check(child.host.events.isEmpty(), "nothing carried is notified twice: " + child.host.events);
        step(parent, child);
        check(child.host.events.isEmpty() && parent.host.events.isEmpty(), "an idle subnet notifies nothing");
    }

    /**
     * 3.0.3 audit of the carried changes ({@link LedgerTotals#carry}, {@link DrainedIds}): a key a pull takes to 0, then
     * back up and to 0 again in later pulls (carried several times), a key that appears only between pulls, and a
     * subnet ledger that starts again from scratch (reset) inside a pull with changes still carried. The subnet's own
     * next update leaves its cached inventory equal to AE2's listing of the same mounts, notifies each change once as
     * AE2's own update does, and leaves nothing behind for the update after it.
     */
    private static void carriedChangesSurviveZeroAndReset() throws ReflectiveOperationException {
        LedgerWorld parent = new LedgerWorld();
        LedgerWorld child = new LedgerWorld();
        LedgerWorld.Basic basic = new LedgerWorld.Basic();
        AEKey a = new FixtureSupport.Key("carry_a");
        AEKey b = new FixtureSupport.Key("carry_b");
        AEKey d = new FixtureSupport.Key("carry_d");
        basic.insert(a, 10, Actionable.MODULATE, null);
        basic.insert(b, 4, Actionable.MODULATE, null);
        child.network.mount(0, basic);
        link(parent, 0, child.network);
        step(child, parent);

        basic.extract(a, 10, Actionable.MODULATE, null);
        step(parent);
        basic.insert(a, 3, Actionable.MODULATE, null);
        step(parent);
        basic.extract(a, 3, Actionable.MODULATE, null);
        basic.insert(d, 5, Actionable.MODULATE, null);
        step(parent);
        check(child.host.stacks.get(a) == 10 && child.host.stacks.get(d) == 0 && parent.host.stacks.get(a) == 0
                && parent.host.stacks.get(d) == 5, "pulls carry a to 0 three times and d once, the subnet's cache waits");
        step(child);
        check(child.host.stacks.get(a) == 0 && child.host.stacks.get(d) == 5 && !child.host.amounts.containsKey(a),
                "the subnet's own update withdraws a and publishes d, as AE2's listing");
        step(child);
        check(child.host.events.isEmpty(), "nothing carried stays for the next update: " + child.host.events);

        basic.insert(a, 7, Actionable.MODULATE, null);
        basic.extract(d, 5, Actionable.MODULATE, null);
        step(parent);
        child.ledger.invalidate();
        basic.insert(b, 2, Actionable.MODULATE, null);
        step(parent);
        check(parent.host.stacks.get(a) == 7 && parent.host.stacks.get(d) == 0 && parent.host.stacks.get(b) == 6,
                "a pull that starts the subnet's ledger again reads its whole truth");
        step(child);
        check(child.host.stacks.get(a) == 7 && child.host.stacks.get(d) == 0 && child.host.stacks.get(b) == 6
                && !child.host.amounts.containsKey(d), "changes carried before the reset are published after it");
        step(child, parent);
        check(child.host.events.isEmpty() && parent.host.events.isEmpty(), "an idle subnet notifies nothing after it");
        System.out.println("  carried changes: zero, re-increase, repeated carries and a reset inside a pull equal AE2");
    }

    private static void subnetChangesAreFedInTheSameUpdate() throws ReflectiveOperationException {
        LedgerWorld parent = new LedgerWorld();
        LedgerWorld child = new LedgerWorld();
        LedgerWorld.Registry registry = new LedgerWorld.Registry();
        LedgerWorld.Infinity infinity = new LedgerWorld.Infinity(registry);
        LedgerWorld.Basic basic = new LedgerWorld.Basic();
        AEKey a = new FixtureSupport.Key("order_a");
        AEKey b = new FixtureSupport.Key("order_b");
        infinity.insert(a, 100, Actionable.MODULATE, null);
        basic.insert(b, 7, Actionable.MODULATE, null);
        child.network.mount(0, infinity);
        child.network.mount(1, basic);
        MEStorage edge = link(parent, 0, child.network);
        step(child, parent);

        Counts idle = new Counts();
        for (int i = 0; i < 250; i++) {
            step(parent);
        }
        check(idle.skips() == 250 && idle.polled() == 0, "an idle subnet costs O(1): " + idle.skips());

        Counts change = new Counts();
        infinity.insert(a, 5, Actionable.MODULATE, null);
        step(parent);
        check(parent.host.stacks.get(a) == 105, "parent first: the subnet ledger is brought up to date first");
        step(child);
        basic.extract(b, 7, Actionable.MODULATE, null);
        step(parent);
        basic.insert(b, 2, Actionable.MODULATE, null);
        step(child);
        basic.insert(b, 1, Actionable.MODULATE, null);
        step(parent, child);
        check(parent.host.stacks.get(b) == 3, "a change made again after the subnet updated is read in the next cascade");

        Object store = infinity.aco$storeIdentity();
        infinity.extract(a, Long.MAX_VALUE, Actionable.MODULATE, null);
        step(parent);
        infinity.insert(a, 9, Actionable.MODULATE, null);
        step(parent);
        check(infinity.aco$storeIdentity() != store, "the infinity cell replaced its store");
        LedgerWorld.Basic added = new LedgerWorld.Basic();
        AEKey c = new FixtureSupport.Key("order_c");
        added.insert(c, 3, Actionable.MODULATE, null);
        child.network.mount(4, added);
        step(parent);
        child.network.unmount(added);
        step(parent, child);
        check(change.polled() == 0 && change.seeds() == 0 && fed(parent, edge),
                "store swaps and subnet mount changes are the subnet ledger's business: the edge is never listed");

        LedgerWorld top = new LedgerWorld();
        LedgerWorld left = new LedgerWorld();
        link(top, 0, parent.network);
        link(top, 1, left.network);
        link(left, 0, child.network);
        step(top, parent, left, child);
        basic.insert(b, 4, Actionable.MODULATE, null);
        step(top);
        check(top.host.stacks.get(b) == 14, "a diamond reads the shared subnet twice, updated once in the cascade");
        step(left, parent, child, top);
        System.out.println("  update order: " + idle.skips() + "/250 idle updates O(1), parent-first and same-tick"
                + " re-changes exact, store swaps and mounts inside the subnet never list the edge");
    }

    // --- mixed, nested and empty ----------------------------------------------------------------------

    private static void mixedNestedAndEmptySubnets() throws ReflectiveOperationException {
        LedgerWorld parent = new LedgerWorld();
        LedgerWorld child = new LedgerWorld();
        LedgerWorld grandchild = new LedgerWorld();
        LedgerWorld empty = new LedgerWorld();
        LedgerWorld.Bus bus = new LedgerWorld.Bus();
        LedgerWorld.Basic cell = new LedgerWorld.Basic();
        LedgerWorld.Basic deep = new LedgerWorld.Basic();
        AEKey busKey = new FixtureSupport.Key("mixed_bus");
        AEKey cellKey = new FixtureSupport.Key("mixed_cell");
        cell.insert(cellKey, 30, Actionable.MODULATE, null);
        deep.insert(cellKey, 12, Actionable.MODULATE, null);
        child.network.mount(0, bus);
        child.network.mount(1, cell);
        grandchild.network.mount(0, deep);
        link(child, 2, grandchild.network);
        MEStorage edge = link(parent, 0, child.network);
        MEStorage hollow = link(parent, 1, empty.network);
        step(grandchild, empty, child, parent);
        check(fed(parent, edge) && fed(parent, hollow), "mixed and empty subnets are read from their ledgers");

        Counts counts = new Counts();
        for (int i = 0; i < 20; i++) {
            bus.rows.put(busKey, i + 1L);
            deep.insert(cellKey, 1, Actionable.MODULATE, null);
            step(parent);
        }
        check(parent.host.stacks.get(busKey) == 20 && parent.host.stacks.get(cellKey) == 62,
                "the subnet's storage bus and its nested subnet are published at once");
        check(counts.polled() == 20 && counts.journals() == 40 && counts.seeds() == 0 && fed(parent, edge),
                "only the subnet's own storage bus is listed, by the subnet's ledger; both feeds read journals");
        AEKey late = new FixtureSupport.Key("late");
        LedgerWorld.Basic arrived = new LedgerWorld.Basic();
        arrived.insert(late, 5, Actionable.MODULATE, null);
        empty.network.mount(0, arrived);
        step(parent, child, grandchild, empty);
        check(parent.host.stacks.get(late) == 5, "a cell mounted in the empty subnet is fed in the next update");
        System.out.println("  mixed/nested/empty: the parent never looks at the subnet's mounts");
    }

    // --- randomized -----------------------------------------------------------------------------------

    /** The grids and cells of the randomized test. */
    private static final class Mesh {
        final LedgerWorld parent;
        final LedgerWorld child;
        final LedgerWorld grandchild;
        final LedgerWorld.Infinity infinity = new LedgerWorld.Infinity(new LedgerWorld.Registry());
        final LedgerWorld.Basic basic = new LedgerWorld.Basic();
        final LedgerWorld.Basic twice = new LedgerWorld.Basic();
        final LedgerWorld.Basic deep = new LedgerWorld.Basic();
        final LedgerWorld.Basic local = new LedgerWorld.Basic();
        final LedgerWorld.Bus bus = new LedgerWorld.Bus();
        final List<AEKey> keys = new ArrayList<>();
        final AEKey anchor = new FixtureSupport.Key("mesh_anchor");
        final MEStorage edge;

        Mesh() throws ReflectiveOperationException {
            parent = new LedgerWorld();
            child = new LedgerWorld();
            grandchild = new LedgerWorld();
            for (int i = 0; i < 16; i++) {
                keys.add(new FixtureSupport.Key("mesh" + i));
            }
            infinity.insert(anchor, 1, Actionable.MODULATE, null);
            child.network.mount(0, infinity);
            child.network.mount(1, basic);
            child.network.mount(2, twice);
            child.network.mount(3, twice);
            child.network.mount(4, bus);
            grandchild.network.mount(0, deep);
            link(child, 5, grandchild.network);
            parent.network.mount(0, local);
            edge = link(parent, 1, child.network);
        }
    }

    private static void subnetAgainstAe2Randomized() throws ReflectiveOperationException {
        Mesh mesh = new Mesh();
        step(mesh.grandchild, mesh.child, mesh.parent);
        Random random = new Random(1200L);
        Counts counts = new Counts();
        for (int i = 0; i < 1500; i++) {
            mutate(random, mesh);
            stepInRandomOrder(random, mesh);
            check(fed(mesh.parent, mesh.edge), "the subnet edge is fed at every update");
        }
        check(counts.journals() > 0 && counts.polled() > 0, "the subnet ledger lists its own bus, the edge reads journals");
        System.out.println("  randomized: 1500 cascades in random order equal to AE2 on all three grids, "
                + counts.journals() + " journal reads, " + counts.skips() + " skipped, edge never listed");
    }

    private static void stepInRandomOrder(Random random, Mesh mesh) throws ReflectiveOperationException {
        switch (random.nextInt(4)) {
            case 0 -> step(mesh.parent);
            case 1 -> step(mesh.child, mesh.parent);
            case 2 -> step(mesh.parent, mesh.grandchild, mesh.child);
            default -> step(mesh.grandchild, mesh.parent, mesh.child);
        }
        if (random.nextInt(3) == 0) {
            mutate(random, mesh);
            step(mesh.parent);
        }
    }

    /** Random I/O on the subnet cells, its storage bus and the parent's own cell. */
    private static void mutate(Random random, Mesh mesh) {
        AEKey key = mesh.keys.get(random.nextInt(mesh.keys.size()));
        long amount = 1 + random.nextInt(900);
        switch (random.nextInt(9)) {
            case 0 -> mesh.infinity.extract(key, amount, Actionable.MODULATE, null);
            case 1 -> mesh.basic.extract(key, amount, Actionable.MODULATE, null);
            case 2 -> mesh.twice.insert(key, amount, Actionable.MODULATE, null);
            case 3 -> mesh.deep.insert(key, amount, Actionable.MODULATE, null);
            case 4 -> mesh.deep.extract(key, amount, Actionable.MODULATE, null);
            case 5 -> mesh.bus.rows.put(key, amount);
            case 6 -> mesh.local.insert(key, amount, Actionable.MODULATE, null);
            case 7 -> mesh.basic.insert(key, amount, Actionable.MODULATE, null);
            default -> mesh.infinity.insert(key, amount, Actionable.MODULATE, null);
        }
    }

    // --- Long.MAX_VALUE -------------------------------------------------------------------------------

    private static void saturatedSubnetSums() throws ReflectiveOperationException {
        LedgerWorld parent = new LedgerWorld();
        LedgerWorld first = new LedgerWorld();
        LedgerWorld second = new LedgerWorld();
        LedgerWorld.Infinity big = new LedgerWorld.Infinity(new LedgerWorld.Registry());
        LedgerWorld.Infinity other = new LedgerWorld.Infinity(new LedgerWorld.Registry());
        LedgerWorld.Basic small = new LedgerWorld.Basic();
        AEKey key = new FixtureSupport.Key("huge");
        BigInteger beyond = BigInteger.TWO.pow(64).add(BigInteger.valueOf(7));
        big.insertBig(key, beyond);
        small.insert(key, 5, Actionable.MODULATE, null);
        first.network.mount(0, big);
        first.network.mount(1, small);
        MEStorage edge = link(parent, 0, first.network);
        step(first, parent);
        check(parent.host.stacks.get(key) == Long.MAX_VALUE, "2^64 + 12 in the subnet is published saturated");
        check(exact(parent, key).equals(beyond.add(BigInteger.valueOf(5))), "the parent holds 2^64 + 12 exactly");

        big.extract(key, Long.MAX_VALUE, Actionable.MODULATE, null);
        big.extract(key, Long.MAX_VALUE, Actionable.MODULATE, null);
        big.insert(key, Long.MAX_VALUE - 15, Actionable.MODULATE, null);
        step(parent);
        check(exact(parent, key).equals(BigInteger.valueOf(Long.MAX_VALUE - 1)), "MAX - 1: no excess");
        long[] moves = {1, 1, -2, 1, 1, 1, -3, 2};
        for (long move : moves) {
            if (move > 0) {
                big.insert(key, move, Actionable.MODULATE, null);
            } else {
                big.extract(key, -move, Actionable.MODULATE, null);
            }
            step(parent, first);
        }
        check(exact(parent, key).equals(BigInteger.valueOf(Long.MAX_VALUE).add(BigInteger.ONE)),
                "MAX - 1, MAX, MAX + 1 and back end exact at MAX + 1");

        other.insertBig(key, LedgerWorld.LONG_MAX.add(BigInteger.ONE));
        second.network.mount(0, other);
        MEStorage edge2 = link(parent, 1, second.network);
        step(second, parent);
        check(exact(parent, key).equals(LedgerWorld.LONG_MAX.add(BigInteger.ONE).shiftLeft(1)),
                "two saturated edges add exactly to 2^64");
        check(parent.host.stacks.get(key) == Long.MAX_VALUE, "and publish saturated");
        parent.network.unmount(edge);
        parent.network.unmount(edge2);
        step(parent);
        check(parent.host.stacks.isEmpty() && exact(parent, key).signum() == 0, "unmount withdraws every excess");
        System.out.println("  Long.MAX_VALUE: 2^64 + 12, MAX - 1 to MAX + 1 and back, two saturated edges exact");
    }

    private static BigInteger exact(LedgerWorld world, AEKey key) {
        LedgerTotals totals = world.ledger.totals();
        BigInteger beyond = totals.beyondLong(key);
        BigInteger clamped = BigInteger.valueOf(totals.exactClamped(key));
        return beyond == null ? clamped : clamped.add(beyond);
    }

    // --- cycles ---------------------------------------------------------------------------------------

    /**
     * Storage buses in a cycle (3.0.1 item 7.1): every grid on the cycle falls back to AE2's own update, whatever
     * order the grids update in, and stays there until some grid mounts or unmounts; the ledger publishes nothing
     * of an update that lay on a cycle. A grid that only reads the cycle keeps its ledger and lists the edge,
     * which the in-use marks make exact. A cycle through a wrapper the feed cannot see is found by the listing
     * that comes back to a grid whose ledger is listing. Every grid is compared with AE2's own update.
     */
    private static void cyclesFallBackToAe2() throws ReflectiveOperationException {
        LedgerWorld a = new LedgerWorld();
        LedgerWorld b = new LedgerWorld();
        LedgerWorld reader = new LedgerWorld();
        LedgerWorld top = new LedgerWorld();
        AEKey shared = new FixtureSupport.Key("cycle_shared");
        AEKey key = new FixtureSupport.Key("cycle_reader");
        a.network.mount(0, cell(shared, 5));
        b.network.mount(0, cell(shared, 7));
        MEStorage ab = link(a, 1, b.network);
        link(b, 1, a.network);
        reader.network.mount(0, cell(key, 8));
        MEStorage ra = link(reader, 1, a.network);
        MEStorage tr = link(top, 0, reader.network);
        Counts first = new Counts();
        check(served(a, b, reader, top).equals("--++"), "the cycle falls back to AE2, its readers keep their ledgers");
        check(first.cycles() == 2, "both grids of the cycle are found once: " + first.cycles());
        Random random = new Random(77L);
        Counts steady = new Counts();
        LedgerWorld[] worlds = {a, b, reader, top};
        for (int i = 0; i < 300; i++) {
            LedgerWorld world = worlds[random.nextInt(worlds.length)];
            check(world.stepOrAe2() == (world == reader || world == top), "the same grids serve in any order");
        }
        check(steady.cycles() == 0, "a grid on a cycle rests until a mount moves");
        check(top.host.stacks.get(shared) == 12 && top.host.stacks.get(key) == 8, "the readers are exact");

        LedgerWorld c = new LedgerWorld();
        link(b, 2, c.network);
        link(c, 0, a.network);
        Counts three = new Counts();
        check(served(b, c, a, reader).equals("---+"), "a mount moves the epoch: three grids fall back to AE2");
        check(three.cycles() >= 3, "and are found again: " + three.cycles());
        hiddenCycleIsFound();

        b.network.unmount(b.network.aco$mounts().get(1).get(0));
        c.network.unmount(c.network.aco$mounts().get(0).get(0));
        check(served(a, b, c, reader, top).equals("+++++"), "once the cycles are gone every grid serves again");
        check(fed(a, ab) && fed(reader, ra) && fed(top, tr), "and every edge is fed again");
        System.out.println("  cycles: 2 and 3 grids and a hidden one fall back to AE2 in any order; readers stay exact");
    }

    /** A cycle through a wrapper the feed cannot see: the listing that comes back to a listing grid closes it. */
    private static void hiddenCycleIsFound() throws ReflectiveOperationException {
        LedgerWorld d = new LedgerWorld();
        LedgerWorld e = new LedgerWorld();
        AEKey key = new FixtureSupport.Key("hidden_cycle");
        d.network.mount(0, cell(key, 3));
        d.network.mount(1, new DelegatingMEInventory(e.network));
        link(e, 0, d.network);
        check(served(d, e).equals("--") && served(e, d).equals("--"), "a hidden cycle falls back to AE2 in any order");
    }

    /** One update of each grid in order, as in-game; "+" where the ledger served, "-" where AE2's own ran. */
    private static String served(LedgerWorld... worlds) throws ReflectiveOperationException {
        StringBuilder verdicts = new StringBuilder();
        for (LedgerWorld world : worlds) {
            boolean served = world.stepOrAe2();
            if (served) {
                LedgerAudit.check(world.host, world.network, world.ledger);
            }
            verdicts.append(served ? '+' : '-');
        }
        return verdicts.toString();
    }

    private static MEStorage cell(AEKey key, long amount) {
        LedgerWorld.Basic cell = new LedgerWorld.Basic();
        cell.insert(key, amount, Actionable.MODULATE, null);
        return cell;
    }

    /**
     * An exception in the middle of a cascade (3.0.1 item 7.1): the subnet's listing throws while the parent's
     * update pulls it. Nothing of either update is published, the cascade unwinds, and the next updates start
     * from scratch and match AE2.
     */
    private static void exceptionLeavesNothingBehind() throws ReflectiveOperationException {
        LedgerWorld parent = new LedgerWorld();
        LedgerWorld child = new LedgerWorld();
        AEKey key = new FixtureSupport.Key("thrown");
        child.network.mount(0, cell(key, 4));
        Throwing throwing = new Throwing();
        child.network.mount(1, throwing);
        link(parent, 0, child.network);
        step(child, parent);
        throwing.armed = true;
        child.network.mount(2, cell(key, 6));
        parent.tick++;
        parent.host.events.clear();
        boolean thrown = false;
        try {
            parent.ledger.update(parent.host, parent.tick);
        } catch (IllegalStateException expected) {
            thrown = true;
        }
        check(thrown && parent.host.events.isEmpty(), "the exception propagates and nothing is published");
        check(PullCascade.enter(parent.tick) == 1, "the cascade unwound");
        PullCascade.exit();
        throwing.armed = false;
        step(child, parent);
        check(parent.host.stacks.get(key) == 10, "the next updates start from scratch and match AE2");
        System.out.println("  exceptions: nothing published, the cascade unwinds, the next update is exact");
    }

    /** A mount whose listing throws while armed. */
    private static final class Throwing implements MEStorage {
        private boolean armed;

        @Override
        public void getAvailableStacks(KeyCounter out) {
            if (armed) {
                throw new IllegalStateException("listing failed");
            }
        }

        @Override
        public Component getDescription() {
            return Component.literal("throwing");
        }
    }

    // --- unusable ledgers, unmounting, readers --------------------------------------------------------

    private static void unusableAndUnmountedSubnets() throws ReflectiveOperationException {
        LedgerWorld parent = new LedgerWorld();
        LedgerWorld child = new LedgerWorld();
        LedgerWorld.Basic cell = new LedgerWorld.Basic();
        AEKey key = new FixtureSupport.Key("gone");
        cell.insert(key, 40, Actionable.MODULATE, null);
        child.network.mount(0, cell);
        MEStorage edge = link(parent, 0, child.network);
        step(parent);
        check(!fed(parent, edge), "before the subnet's ledger has updated, the edge is listed");
        step(child, parent);
        check(fed(parent, edge), "then it is fed");

        Counts invalidated = new Counts();
        child.ledger.invalidate();
        cell.insert(key, 2, Actionable.MODULATE, null);
        step(parent);
        check(invalidated.seeds() == 1 && parent.host.stacks.get(key) == 42,
                "an invalidated subnet ledger starts over and its readers read it in full once");

        Field inUse = NetworkStorage.class.getDeclaredField("mountsInUse");
        inUse.setAccessible(true);
        inUse.set(child.network, true);
        Counts unusable = new Counts();
        check(!child.ledger.update(child.host, child.tick + 1), "a subnet with mounts in use declines");
        inUse.set(child.network, false);
        step(parent);
        check(unusable.seeds() == 1 && fed(parent, edge), "its readers read it in full after it served again");

        LedgerWorld opaque = new LedgerWorld();
        MEStorage hidden = new DelegatingMEInventory(child.network);
        opaque.network.mount(0, hidden);
        step(opaque);
        check(!fed(opaque, hidden) && opaque.host.stacks.get(key) == 42, "behind an opaque wrapper it is listed");

        parent.network.unmount(edge);
        step(parent, child);
        check(parent.host.stacks.isEmpty() && child.ledger.journal().readers() == 0,
                "unmount withdraws the rows and unsubscribes");
        System.out.println("  fallbacks: unbound, invalidated, in-use and opaque subnets; unmount cleans up");
    }

    private static void thirtyTwoReadersStayFed() throws ReflectiveOperationException {
        LedgerWorld child = new LedgerWorld();
        LedgerWorld.Basic cell = new LedgerWorld.Basic();
        AEKey key = new FixtureSupport.Key("shared");
        child.network.mount(0, cell);
        step(child);
        List<LedgerWorld> readers = new ArrayList<>();
        for (int i = 0; i < 32; i++) {
            LedgerWorld reader = new LedgerWorld();
            link(reader, 0, child.network);
            step(reader);
            readers.add(reader);
        }
        Counts counts = new Counts();
        for (int i = 0; i < 10; i++) {
            cell.insert(key, 1, Actionable.MODULATE, null);
            for (LedgerWorld reader : readers) {
                step(reader);
            }
        }
        check(counts.seeds() == 0 && counts.journals() == 320, "32 readers of one subnet keep their journals");
        check(readers.get(0).host.stacks.get(key) == 10 && child.ledger.journal().readers() == 32, "all exact");
        System.out.println("  readers: 32 grids read one subnet's journal without full reads");
    }
}
