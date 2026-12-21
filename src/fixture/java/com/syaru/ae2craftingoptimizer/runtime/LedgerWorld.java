package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import appeng.api.config.Actionable;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IStackWatcher;
import appeng.api.networking.security.IActionSource;
import appeng.api.networking.storage.IStorageWatcherNode;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import appeng.me.service.StorageService;
import appeng.me.storage.NetworkStorage;
import com.syaru.ae2craftingoptimizer.api.InfinityCellView;
import com.syaru.ae2craftingoptimizer.api.LedgerHost;
import com.syaru.ae2craftingoptimizer.api.MountTable;
import com.syaru.ae2craftingoptimizer.api.TrackedCell;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMaps;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import net.minecraft.network.chat.Component;

/**
 * One grid for the ledger fixtures: a network storage with mounts, the ledger under test, and AE2's
 * own {@code StorageService.updateCachedStacks} as the reference, with an all-stacks watcher. A grid can
 * mount another grid's network storage (a storage subnet); the other grid's ledger may then be updated by
 * this grid's update, so a grid's notifications are compared as their net effect since its last step.
 */
final class LedgerWorld {
    static final BigInteger LONG_MAX = BigInteger.valueOf(Long.MAX_VALUE);

    final Network network = new Network();
    final Host host = new Host(network);
    final FlatNetworkLedger ledger = host.ledger;
    final StorageService reference = new StorageService();
    final List<Event> referenceEvents = new ArrayList<>();
    private final Method referenceUpdate;
    private Map<AEKey, Long> lastCompared = new HashMap<>();
    long tick;
    int referenceUpdates;
    long wrappedKeys;

    LedgerWorld() throws ReflectiveOperationException {
        Field storage = StorageService.class.getDeclaredField("storage");
        storage.setAccessible(true);
        storage.set(reference, network);
        reference.addNode(watcherNode(new Recorder(referenceEvents)), null);
        referenceUpdate = StorageService.class.getDeclaredMethod("updateCachedStacks");
        referenceUpdate.setAccessible(true);
    }

    /** One ledger update and one AE2 update of the same network; compares values and notifications. */
    void step() throws ReflectiveOperationException {
        check(stepOrAe2(), "the ledger serves the update");
    }

    /**
     * One update as in-game: the ledger's, compared with AE2's own as {@link #step} does, or, when the ledger
     * declines, AE2's own update, whose cached inventory the host then holds. Returns whether the ledger served.
     */
    boolean stepOrAe2() throws ReflectiveOperationException {
        tick++;
        host.events.clear();
        if (!ledger.update(host, tick)) {
            tick--;
            referenceOnly();
            return false;
        }
        referenceEvents.clear();
        Infinity.LISTING_ALLOWED[0] = false;
        referenceUpdate.invoke(reference);
        Infinity.LISTING_ALLOWED[0] = true;
        referenceUpdates++;
        compare();
        host.sinceCompare.clear();
        lastCompared = FixtureSupport.snapshot(host.stacks);
        return true;
    }

    /**
     * The ledger declined: AE2's own update writes the cached inventory that the ledger also serves.
     * The host receives exactly what AE2 wrote.
     */
    void referenceOnly() throws ReflectiveOperationException {
        tick++;
        referenceUpdate.invoke(reference);
        host.stacks.clear();
        host.amounts.clear();
        for (Map.Entry<AEKey, Long> row : FixtureSupport.snapshot(reference.getCachedInventory()).entrySet()) {
            host.stacks.set(row.getKey(), row.getValue());
            host.amounts.put(row.getKey(), row.getValue().longValue());
        }
        host.sinceCompare.clear();
        lastCompared = FixtureSupport.snapshot(host.stacks);
    }

    private void compare() {
        KeyCounter expected = reference.getCachedInventory();
        Set<AEKey> keys = new HashSet<>(FixtureSupport.snapshot(expected).keySet());
        keys.addAll(FixtureSupport.snapshot(host.stacks).keySet());
        Set<AEKey> wrapped = new HashSet<>();
        for (AEKey key : keys) {
            long want = expected.get(key);
            if (want < 0) {
                wrapped.add(key);
                wrappedKeys++;
                check(host.stacks.get(key) == Long.MAX_VALUE, "AE2 wrapped " + key + ", the ledger saturates");
            } else {
                check(host.stacks.get(key) == want, "published " + key + ": " + host.stacks.get(key) + " != " + want);
                check(host.amounts.getLong(key) == want, "cached amount of " + key);
            }
        }
        compareEvents(wrapped);
    }

    /**
     * Same notifications per key (count and value) in this update, every change before every withdrawal, and
     * the same net effect since the last step, where updates pulled by another grid's update took part.
     */
    private void compareEvents(Set<AEKey> wrapped) {
        once(host.events, wrapped);
        Map<AEKey, Long> mine = net(host.sinceCompare, wrapped);
        Map<AEKey, Long> theirs = once(referenceEvents, wrapped);
        check(mine.equals(theirs), "watcher notifications differ: " + mine + " vs " + theirs);
        check(phased(host.events) && phased(referenceEvents), "changes are notified before withdrawals");
    }

    /** The last notification per key since the last step, without keys that ended where they started. */
    private Map<AEKey, Long> net(List<Event> events, Set<AEKey> wrapped) {
        Map<AEKey, Long> last = new HashMap<>();
        for (Event event : events) {
            if (!wrapped.contains(event.key())) {
                last.put(event.key(), event.amount());
            }
        }
        last.entrySet().removeIf(row -> row.getValue().equals(lastCompared.getOrDefault(row.getKey(), 0L)));
        return last;
    }

    private static Map<AEKey, Long> once(List<Event> events, Set<AEKey> wrapped) {
        Map<AEKey, Long> result = new HashMap<>();
        for (Event event : events) {
            if (!wrapped.contains(event.key())) {
                check(result.put(event.key(), event.amount()) == null, "one notification per key: " + event.key());
            }
        }
        return result;
    }

    private static boolean phased(List<Event> events) {
        boolean withdrawing = false;
        for (Event event : events) {
            if (event.amount() == 0) {
                withdrawing = true;
            } else if (withdrawing) {
                return false;
            }
        }
        return true;
    }

    record Event(AEKey key, long amount) {
    }

    /**
     * A grid node whose only service is {@code watcher}: AE2's {@code StorageService.addNode} makes its watcher of the
     * service's interests and hands it over ({@link Recorder#updateWatcher}).
     */
    private static IGridNode watcherNode(IStorageWatcherNode watcher) {
        return (IGridNode) Proxy.newProxyInstance(LedgerWorld.class.getClassLoader(), new Class<?>[] {IGridNode.class},
                (self, method, args) -> switch (method.getName()) {
                    case "getService" -> args[0] == IStorageWatcherNode.class ? watcher : null;
                    case "hashCode" -> System.identityHashCode(self);
                    case "equals" -> self == args[0];
                    case "toString" -> "watcher node";
                    default -> throw new AssertionError(method.getName());
                });
    }

    private record Recorder(List<Event> events) implements IStorageWatcherNode {
        /** AE2 hands over the watcher it made for this node: it watches every stack. */
        @Override
        public void updateWatcher(IStackWatcher newWatcher) {
            newWatcher.setWatchAll(true);
        }

        @Override
        public void onStackChange(AEKey what, long amount) {
            events.add(new Event(what, amount));
        }
    }

    /** NetworkStorage with the mount table and ledger binding the NetworkStorage mixin exposes. */
    static final class Network extends NetworkStorage implements MountTable {
        int mountReads;
        /**
         * AE2's mount table ({@code priorityInventory}, highest priority first, as its {@code PRIORITY_SORTER}), made
         * here and handed to the storage, so the mount table view reads it with its type.
         */
        private final NavigableMap<Integer, List<MEStorage>> mounts = new TreeMap<>((a, b) -> Integer.compare(b, a));
        private int generation;
        private LedgerHost ledgerHost;
        private int listingDepth;

        Network() {
            write("priorityInventory", mounts);
        }

        @Override
        public void aco$ledgerListing(int depth) {
            listingDepth = depth;
            write("mountsInUse", depth != 0);
        }

        @Override
        public void getAvailableStacks(KeyCounter out) {
            if (listingDepth != 0) {
                PullCascade.listedWhileListing(listingDepth);
            }
            super.getAvailableStacks(out);
        }

        @Override
        public void mount(int priority, MEStorage inventory) {
            super.mount(priority, inventory);
            generation++;
            PullCascade.mountsChanged();
        }

        @Override
        public void unmount(MEStorage inventory) {
            super.unmount(inventory);
            generation++;
            PullCascade.mountsChanged();
        }

        @Override
        public LedgerHost aco$ledgerHost() {
            return ledgerHost;
        }

        @Override
        public void aco$bindLedgerHost(LedgerHost host) {
            ledgerHost = host;
        }

        @Override
        public NavigableMap<Integer, List<MEStorage>> aco$mounts() {
            mountReads++;
            return mounts;
        }

        @Override
        public boolean aco$mountsInUse() {
            return (Boolean) read("mountsInUse");
        }

        @Override
        public int aco$mountGeneration() {
            return generation;
        }

        private Object read(String name) {
            try {
                Field field = NetworkStorage.class.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(this);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        }

        private void write(String name, Object value) {
            try {
                Field field = NetworkStorage.class.getDeclaredField(name);
                field.setAccessible(true);
                field.set(this, value);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        }
    }

    /** The storage service as the ledger mixin exposes it, with its own ledger. */
    static final class Host implements LedgerHost {
        final KeyCounter stacks = new KeyCounter();
        final Object2LongOpenHashMap<AEKey> amounts = new Object2LongOpenHashMap<>();
        /** The notifications of the current step's own update. */
        final List<Event> events = new ArrayList<>();
        /** Every notification since the last step compared, including updates another grid pulled. */
        final List<Event> sinceCompare = new ArrayList<>();
        final FlatNetworkLedger ledger = new FlatNetworkLedger();
        /** The cached inventory when the first notification since it was cleared came. */
        Map<AEKey, Long> atFirstNotice;
        private final Network network;

        Host(Network network) {
            this.network = network;
        }

        @Override
        public NetworkStorage aco$storage() {
            return network;
        }

        @Override
        public KeyCounter aco$cachedStacks() {
            return stacks;
        }

        @Override
        public Object2LongMap<AEKey> aco$cachedAmounts() {
            return amounts;
        }

        @Override
        public void aco$post(AEKey what, long amount) {
            if (atFirstNotice == null) {
                atFirstNotice = FixtureSupport.snapshot(stacks);
            }
            events.add(new Event(what, amount));
            sinceCompare.add(new Event(what, amount));
        }

        @Override
        public FlatNetworkLedger aco$ledger() {
            return ledger;
        }
    }

    /** An external inventory (storage bus): listed with plain 64-bit adds, changed behind the ledger's back. */
    static final class Bus implements MEStorage {
        final Object2LongOpenHashMap<AEKey> rows = new Object2LongOpenHashMap<>();

        @Override
        public void getAvailableStacks(KeyCounter out) {
            for (Object2LongMap.Entry<AEKey> row : rows.object2LongEntrySet()) {
                out.add(row.getKey(), row.getLongValue());
            }
        }

        @Override
        public Component getDescription() {
            return Component.literal("bus");
        }
    }

    /** The ExtendedAE Plus 1.5.5 storage registry: UUID to storage; every change bumps the generation. */
    static final class Registry {
        final Map<UUID, Storage> cells = new HashMap<>();

        Storage getOrCreate(UUID uuid) {
            if (!cells.containsKey(uuid)) {
                cells.put(uuid, new Storage());
                InfinityStores.bump();
            }
            return cells.get(uuid);
        }

        void remove(UUID uuid) {
            cells.remove(uuid);
            InfinityStores.bump();
        }
    }

    static final class Storage {
        final Object2ObjectOpenHashMap<AEKey, BigInteger> amounts = new Object2ObjectOpenHashMap<>();
    }

    /**
     * An infinity cell with the ExtendedAE Plus 1.5.5 semantics (insert, extract, clearCellData and
     * the saturating getAvailableStacks copied from 620ffe3f) and the cache contract of the tracking
     * mixin: the resolved storage is reused while the registry generation is unchanged.
     */
    static final class Infinity implements MEStorage, TrackedCell, InfinityCellView {
        /** False while AE2's reference update lists the network, so that only the ledger is counted. */
        static final boolean[] LISTING_ALLOWED = {true};

        final TrackedCellState state = new TrackedCellState();
        final Registry registry;
        UUID uuid;
        int listings;
        int extractCalls;
        private Storage cached;
        private long cachedGeneration = InfinityStores.UNSEEN;

        Infinity(Registry registry) {
            this.registry = registry;
        }

        private Storage existing() {
            return uuid == null || !registry.cells.containsKey(uuid) ? null : registry.cells.get(uuid);
        }

        private Storage storage() {
            if (cachedGeneration != InfinityStores.generation()) {
                cached = existing();
                cachedGeneration = InfinityStores.generation();
            }
            return cached;
        }

        private BigInteger row(AEKey key) {
            Storage data = storage();
            return data == null ? null : data.amounts.get(key);
        }

        @Override
        public long insert(AEKey what, long amount, Actionable mode, IActionSource source) {
            if (amount == 0) {
                return 0;
            }
            if (mode == Actionable.MODULATE) {
                if (uuid == null) {
                    uuid = UUID.randomUUID();
                }
                registry.getOrCreate(uuid).amounts.merge(what, BigInteger.valueOf(amount), BigInteger::add);
                state.onMutation(what);
            }
            return amount;
        }

        /** Adds a BigInteger amount at once (a cell filled beyond 64 bits over time). */
        void insertBig(AEKey what, BigInteger amount) {
            if (uuid == null) {
                uuid = UUID.randomUUID();
            }
            registry.getOrCreate(uuid).amounts.merge(what, amount, BigInteger::add);
            state.onMutation(what);
        }

        @Override
        public long extract(AEKey what, long amount, Actionable mode, IActionSource source) {
            extractCalls++;
            Storage data = existing();
            BigInteger current = data == null ? BigInteger.ZERO : data.amounts.getOrDefault(what, BigInteger.ZERO);
            if (current.signum() <= 0) {
                return 0;
            }
            BigInteger requested = BigInteger.valueOf(amount);
            if (requested.compareTo(current) >= 0) {
                if (mode == Actionable.MODULATE) {
                    data.amounts.remove(what);
                    if (data.amounts.isEmpty()) {
                        registry.remove(uuid);
                        uuid = null;
                    }
                    state.onMutation(what);
                }
                return current.compareTo(LONG_MAX) > 0 ? Long.MAX_VALUE : current.longValue();
            }
            if (mode == Actionable.MODULATE) {
                data.amounts.put(what, current.subtract(requested));
                state.onMutation(what);
            }
            return amount;
        }

        @Override
        public void getAvailableStacks(KeyCounter out) {
            if (LISTING_ALLOWED[0]) {
                listings++;
            }
            Storage data = existing();
            Map<AEKey, BigInteger> rows = data == null ? Object2ObjectMaps.emptyMap() : data.amounts;
            for (Map.Entry<AEKey, BigInteger> entry : rows.entrySet()) {
                AEKey key = entry.getKey();
                BigInteger amount = entry.getValue();
                if (amount.compareTo(LONG_MAX) > 0) {
                    out.set(key, Long.MAX_VALUE);
                    continue;
                }
                long existing = out.get(key);
                if (existing == Long.MAX_VALUE) {
                    continue;
                }
                long addAmount = amount.longValue();
                long sum = existing + addAmount;
                if (sum < 0 || sum < existing) {
                    out.set(key, Long.MAX_VALUE);
                } else if (addAmount != 0) {
                    out.add(key, addAmount);
                }
            }
        }

        @Override
        public Component getDescription() {
            return Component.literal("infinity");
        }

        @Override
        public TrackedCellState aco$trackState() {
            return state;
        }

        @Override
        public long aco$listedAmount(AEKey key) {
            return InfinityRows.clamp(row(key));
        }

        @Override
        public Object aco$storeIdentity() {
            Storage data = storage();
            return data == null ? this : data;
        }

        @Override
        public boolean aco$holds(AEKey key) {
            BigInteger amount = row(key);
            return amount != null && amount.signum() > 0;
        }

        @Override
        public BigInteger aco$exactAmount(AEKey key) {
            BigInteger amount = row(key);
            return amount == null || amount.signum() <= 0 ? BigInteger.ZERO : amount;
        }

        @Override
        public Map<AEKey, BigInteger> aco$uncachedRows() {
            Storage data = existing();
            return data == null ? Object2ObjectMaps.emptyMap() : data.amounts;
        }
    }

    /** An AE2 basic cell as the tracking mixin sees it: 64-bit rows, journal on MODULATE. */
    static final class Basic implements MEStorage, TrackedCell {
        final TrackedCellState state = new TrackedCellState();
        final Object2LongOpenHashMap<AEKey> rows = new Object2LongOpenHashMap<>();

        @Override
        public long insert(AEKey what, long amount, Actionable mode, IActionSource source) {
            if (mode == Actionable.MODULATE && amount > 0) {
                rows.addTo(what, amount);
                state.onMutation(what);
            }
            return amount;
        }

        @Override
        public long extract(AEKey what, long amount, Actionable mode, IActionSource source) {
            long taken = Math.min(amount, rows.getLong(what));
            if (mode == Actionable.MODULATE && taken > 0) {
                if (rows.addTo(what, -taken) == taken) {
                    rows.removeLong(what);
                }
                state.onMutation(what);
            }
            return taken;
        }

        @Override
        public void getAvailableStacks(KeyCounter out) {
            for (Object2LongMap.Entry<AEKey> row : rows.object2LongEntrySet()) {
                out.add(row.getKey(), row.getLongValue());
            }
        }

        @Override
        public Component getDescription() {
            return Component.literal("basic");
        }

        @Override
        public TrackedCellState aco$trackState() {
            return state;
        }

        @Override
        public long aco$listedAmount(AEKey key) {
            return rows.getLong(key);
        }

        @Override
        public Object aco$storeIdentity() {
            return this;
        }
    }
}
