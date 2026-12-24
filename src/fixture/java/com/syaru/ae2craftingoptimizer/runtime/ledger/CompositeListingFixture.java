package com.syaru.ae2craftingoptimizer.runtime.ledger;

import com.syaru.ae2craftingoptimizer.runtime.FixtureSupport;
import com.syaru.ae2craftingoptimizer.runtime.LedgerWorld;
import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;
import appeng.api.config.Actionable;
import appeng.api.config.IncludeExclude;
import appeng.api.networking.ticking.TickRateModulation;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import appeng.me.storage.CompositeStorage;
import appeng.me.storage.MEInventoryHandler;
import appeng.util.prioritylist.DefaultPriorityList;
import appeng.util.prioritylist.IPartitionList;
import appeng.util.prioritylist.PrecisePriorityList;
import com.syaru.ae2craftingoptimizer.api.DelegateView;
import com.syaru.ae2craftingoptimizer.api.FilterView;
import java.lang.reflect.Field;
import java.math.BigInteger;
import java.util.Map;
import java.util.Random;

/** Use AE2's actual buffer swap, counter, listing and handler. Emulate only the mixin callbacks. */
public final class CompositeListingFixture {
    private static final AEKeyType TYPE = FixtureSupport.type("test_composite", 1);
    private static final AEKey X = new FixtureSupport.Key("ext_x", TYPE);
    private static final AEKey Y = new FixtureSupport.Key("ext_y", TYPE);

    public static void runAll() throws ReflectiveOperationException {
        sameTick();
        filterChanges();
        swapsAndCopies();
        reentry();
        System.out.println("Composite listings: AE2 cache hits, 2500 live updates, filters, same-tick writes, swaps, reentry");
    }

    private static void sameTick() throws ReflectiveOperationException {
        var world = new LedgerWorld();
        var physical = new LedgerWorld.Basic();
        var storage = new External(physical);
        var mount = new Handler(storage);
        world.network.mount(0, mount);
        storage.insert(X, 10, Actionable.MODULATE, null);
        world.step();
        int copies = storage.copies;
        long revision = storage.snapshot.revision();
        for (int i = 0; i < 20; i++) {
            storage.onTick();
            world.step();
        }
        check(storage.copies == copies + 20, "only AE2 copies unchanged lists: " + (storage.copies - copies));
        check(storage.snapshot.revision() == revision, "identical front and back");
        storage.insert(X, 5, Actionable.SIMULATE, null);
        world.step();
        check(world.host.stacks.get(X) == 10, "simulation did not publish");
        storage.insert(X, 5, Actionable.MODULATE, null);
        check(world.updateAtTick(), "forced rebuild at current tick");
        check(world.host.stacks.get(X) == 15, "immediate write");
        storage.extract(X, 7, Actionable.MODULATE, null);
        storage.getAvailableStacks();
        check(world.updateAtTick(), "another reader rebuilt the cache");
        check(world.host.stacks.get(X) == 8, "immediate extraction");
        world.step();
        Random random = new Random(34295L);
        AEKey[] items = new AEKey[31];
        for (int j = 0; j < items.length; j++) items[j] = new FixtureSupport.Key("external" + j, TYPE);
        for (int j = 0; j < 2500; j++) {
            AEKey key = items[random.nextInt(items.length)];
            switch (j % 6) {
                case 0 -> storage.insert(key, random.nextInt(200), Actionable.MODULATE, null);
                case 1 -> storage.extract(key, random.nextInt(200), Actionable.MODULATE, null);
                case 2 -> physical.insert(key, random.nextInt(200), Actionable.MODULATE, null);
                case 3 -> physical.extract(key, random.nextInt(200), Actionable.MODULATE, null);
                case 4 -> storage.getAvailableStacks();
                default -> storage.onTick();
            }
            if (random.nextBoolean()) storage.onTick();
            world.step();
        }
    }

    private static void filterChanges() throws ReflectiveOperationException {
        var world = new LedgerWorld();
        var storage = new External(new LedgerWorld.Basic());
        storage.insert(X, 8, Actionable.MODULATE, null);
        storage.insert(Y, 3, Actionable.MODULATE, null);
        storage.onTick();
        var h = new Handler(storage);
        h.setExtractFiltering(true, true);
        world.network.mount(0, h);
        world.step();
        h.setAllowExtraction(false);
        world.step();
        check(world.host.stacks.get(X) == 0L, "no extraction");
        h.setExtractFiltering(false, false);
        world.step();
        check(world.host.stacks.get(X) == 8L, "unfiltered matches AE2 even when extraction disabled");
        h.setExtractFiltering(true, true);
        h.setAllowExtraction(true);
        var keys = new KeyCounter();
        keys.add(X, 1L);
        h.setPartitionList(new PrecisePriorityList(keys));
        h.setWhitelist(IncludeExclude.WHITELIST);
        world.step();
        check(world.host.stacks.get(X) == 8L && world.host.stacks.get(Y) == 0L, "whitelist");
        keys.remove(X);
        keys.add(Y, 1L);
        world.step();
        check(world.host.stacks.get(X) == 0L && world.host.stacks.get(Y) == 3L, "in-place partition change");
        h.setWhitelist(IncludeExclude.BLACKLIST);
        world.step();
        check(world.host.stacks.get(X) == 8L && world.host.stacks.get(Y) == 0L, "blacklist");
        h.supported = false;
        int calls = storage.copies;
        world.step();
        check(storage.copies == calls + 2, "unsupported path and reference both list normally");
    }

    private static void swapsAndCopies() throws ReflectiveOperationException {
        var world = new LedgerWorld();
        var a = new External(new LedgerWorld.Basic());
        var b = new External(new LedgerWorld.Basic());
        a.insert(X, 7, Actionable.MODULATE, null);
        b.insert(Y, 4, Actionable.MODULATE, null);
        a.onTick();
        b.onTick();
        var h = new Handler(a);
        world.network.mount(0, h);
        world.network.mount(0, h);
        world.step();
        check(world.host.stacks.get(X) == 14, "two occurrences");
        h.swap(b);
        world.step();
        check(world.host.stacks.get(Y) == 8 && world.host.stacks.get(X) == 0, "same revisions, different cache");
        world.network.unmount(h);
        world.step();
        var next = new LedgerWorld.Basic();
        next.insert(X, 18L, Actionable.MODULATE, null);
        b.setStorages(Map.of(TYPE, next));
        world.step();
        b.onTick();
        world.step();
        check(world.host.stacks.get(X) == 18 && world.host.stacks.get(Y) == 0, "replacement follows AE2");
        var sub = new LedgerWorld();
        var cell = new LedgerWorld.Basic();
        cell.insert(X, 42, Actionable.MODULATE, null);
        sub.network.mount(0, cell);
        sub.step();
        h.swap(sub.network);
        world.step();
        h.swap(b);
        world.step();
        check(world.host.stacks.get(X) == 18, "subnet handoff invalidates previous external rows");
        var totals = new LedgerTotals();
        var extreme = new LedgerWorld.Bus();
        extreme.rows.put(X, Long.MIN_VALUE);
        var occurrence = new MountLedger(extreme, null);
        occurrence.refresh(totals, new LedgerScratch(), 1L, false);
        occurrence.withdraw(totals);
        check(totals.mismatches(Map.<AEKey,BigInteger>of()) == 0, "exact withdrawal of MIN_VALUE");
    }

    private static void reentry() {
        var snapshot = new CompositeSnapshot();
        var listing = new KeyCounter();
        snapshot.begin();
        snapshot.complete(listing, true);
        check(snapshot.published() == listing, "published");
        snapshot.begin();
        snapshot.begin();
        snapshot.complete(listing, false);
        check(snapshot.published() == null, "nested rebuild cannot expose partial contents");
        snapshot.complete(listing, false);
        snapshot.invalidate();
        check(snapshot.published() == null, "new backing source");
        snapshot.begin();
        check(snapshot.published() == null, "no return means no reusable rows");
    }

    static final class External extends CompositeStorage implements CompositeSnapshot.View {
        final CompositeSnapshot snapshot = new CompositeSnapshot();
        int copies;

        External(MEStorage physical) { super(Map.of(TYPE, physical)); }
        public CompositeSnapshot aco$cache() { return snapshot; }
        public boolean aco$canReadCache() { return !(boolean) read(CompositeStorage.class, this, "forceCacheRebuild"); }
        public void setStorages(Map<AEKeyType, MEStorage> storages) {
            super.setStorages(storages);
            snapshot.invalidate();
        }
        public TickRateModulation onTick() {
            snapshot.begin();
            var rate = super.onTick();
            snapshot.complete(front(), rate == TickRateModulation.URGENT);
            return rate;
        }
        public void getAvailableStacks(KeyCounter output) {
            copies++;
            boolean forced = !aco$canReadCache();
            if (forced) snapshot.begin();
            super.getAvailableStacks(output);
            if (forced) snapshot.complete(front(), true);
        }
        private KeyCounter front() {
            Object cache = read(CompositeStorage.class, this, "cache");
            return (KeyCounter) read(cache.getClass(), cache, "frontBuffer");
        }
        private static Object read(Class<?> type, Object object, String field) {
            try {
                Field f = type.getDeclaredField(field);
                f.setAccessible(true);
                return f.get(object);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        }
    }

    static final class Handler extends MEInventoryHandler implements FilterView, DelegateView {
        long version;
        boolean supported = true;
        boolean filtered;
        Handler(MEStorage storage) {
            super(storage);
            setExtractFiltering(true, true);
        }
        void swap(MEStorage storage) { setDelegate(storage); }
        public void setAllowExtraction(boolean allow) { super.setAllowExtraction(allow); version++; }
        public void setExtractFiltering(boolean on, boolean show) {
            super.setExtractFiltering(on, show); filtered = show; version++;
        }
        public void setPartitionList(IPartitionList list) { super.setPartitionList(list); version++; }
        public void setWhitelist(IncludeExclude mode) { super.setWhitelist(mode); version++; }
        public MEStorage aco$delegate() { return getDelegate(); }
        public boolean aco$filtersListing() { return filtered; }
        public boolean aco$canWatchListing() { return supported; }
        public boolean aco$allowsListedKey(AEKey key) { return canExtract(key); }
        public boolean aco$fixedPartition() { return getPartitionList() == DefaultPriorityList.INSTANCE; }
        public long aco$listingVersion() { return version; }
    }
}
