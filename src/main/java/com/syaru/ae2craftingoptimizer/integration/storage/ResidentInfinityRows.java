package com.syaru.ae2craftingoptimizer.integration.storage;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import appeng.me.storage.NetworkStorage;
import com.syaru.ae2craftingoptimizer.access.NativeStockCounterAccess;
import it.unimi.dsi.fastutil.HashCommon;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import java.lang.reflect.Field;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.NoSuchElementException;

/** Compiles one real Infinity cell's native-order rows for a live StorageService destination. */
public final class ResidentInfinityRows {
    private static final String MAP = "appeng.api.stacks.AEKey2LongMap$OpenHashMap";
    private static final Field TABLE_KEYS = field("key"), TABLE_GROUPS = field("value"),
            TABLE_CAPACITY = field("n"), TABLE_MASK = field("mask");
    private static final ThreadLocal<Cache> READING = new ThreadLocal<>();

    public static ObjectIterator<Object2ObjectMap.Entry<AEKey, BigInteger>> listing(InfinityStockOwnerMap<?, ?> source,
            Class<?> cell, KeyCounter target, NativeStockCounterAccess access) {
        Cache active = READING.get();
        return active == null || active.target != target ? null : active.listing(source, cell, target, access);
    }

    private static Field field(String name) {
        try {
            Field field = Reference2ObjectOpenHashMap.class.getDeclaredField(name);
            return field.trySetAccessible() ? field : null;
        } catch (ReflectiveOperationException | RuntimeException unknown) {
            return null;
        }
    }

    private static final boolean TABLES_PINNED = NativeStockCounterAccess.hasPinnedOpenHashTable()
            && StorageWatcherSparseProof.matches(KeyCounter.class.getClassLoader(), java.util.Map.of(
                    Reference2ObjectOpenHashMap.class.getName(), "e78caa1a40b973fadeced8b78703135d49f993567ef48dcc5e093711003c3fa9"));

    /** Source rows survive consecutive listings. Destination hints belong to persistent counters. */
    public static final class Cache {
        private IdentityHashMap<InfinityStockOwnerMap<?, ?>, ResidentInfinityRows> previous = new IdentityHashMap<>();
        private IdentityHashMap<InfinityStockOwnerMap<?, ?>, ResidentInfinityRows> seen = new IdentityHashMap<>();
        private final Thread ownerThread = Thread.currentThread();
        private final boolean retainDestinationHints;
        private KeyCounter target;
        private int auditRetry;
        private boolean physicalOwners;

        public Cache() {
            this(true);
        }

        Cache(boolean retainDestinationHints) {
            this.retainDestinationHints = retainDestinationHints;
        }

        public void collect(NetworkStorage network, KeyCounter destination) {
            collectFrom(network, destination);
        }

        /** Fresh owner listing: the same new counter the certified no-arg default would create. */
        public void collectFresh(MEStorage storage, KeyCounter destination) {
            collectFrom(storage, destination);
        }

        private void collectFrom(MEStorage network, KeyCounter destination) {
            Cache outer = READING.get();
            if (Thread.currentThread() != ownerThread || target != null) {
                if (outer != null) READING.remove();
                try { network.getAvailableStacks(destination); }
                finally { if (outer != null) READING.set(outer); }
                return;
            }
            target = destination;
            READING.set(this);
            boolean complete = false;
            try {
                network.getAvailableStacks(destination);
                complete = true;
            } finally {
                target = null;
                if (outer == null) READING.remove(); else READING.set(outer);
                previous.clear();
                if (complete) {
                    var empty = previous;
                    previous = seen;
                    seen = empty;
                } else {
                    seen.clear();
                }
            }
        }

        private ObjectIterator<Object2ObjectMap.Entry<AEKey, BigInteger>> listing(InfinityStockOwnerMap<?, ?> source,
                Class<?> cell, KeyCounter target, NativeStockCounterAccess access) {
            if (InfinitySourceRows.ENABLED || target.getClass() != KeyCounter.class || !TABLES_PINNED
                    || !((Object) target instanceof FilteredStockMerge.ExecutionIndex)) return null;
            if (!physicalOwners) {
                if (auditRetry > 0) { auditRetry--; return null; }
                if (!ResidentStockOwners.mayRead(cell)) { auditRetry = 15; return null; }
                physicalOwners = true;
            } else if (!OrderedStockOwners.nativeRead(cell)) {
                return null;
            }
            var observed = source.observe();
            if (observed == null) { previous.remove(source); seen.remove(source); return null; }
            // Rows and exact values belong to the source; the write table belongs to this listing's counter.
            var groups = (Object) target instanceof FilteredStockMerge.Counter destination ? destination.aco$storageGroups() : null;
            if (groups == null || groups.getClass() != Reference2ObjectOpenHashMap.class) {
                previous.remove(source);
                seen.remove(source);
                return null;
            }
            ResidentInfinityRows saved = seen.get(source);
            if (saved == null) saved = previous.get(source);
            if (saved == null || !saved.advance(observed)) {
                // A membership change can move every successor in the physical source iterator.
                // Recompute at this call site; the native read remains available if it cannot be proved.
                saved = source.seedResidentRows(target, observed);
                if (saved == null) { previous.remove(source); seen.remove(source); return null; }
            }
            seen.put(source, saved);
            return saved.cursor(observed, access, (Reference2ObjectOpenHashMap<?, ?>) groups, retainDestinationHints);
        }
    }

    private final InfinityStockOwnerMap<?, ?> source;
    /** Destination table whose slot/record hints the rows hold; never carried to another counter. */
    private Reference2ObjectOpenHashMap<?, ?> hintGroups;
    private final int capacity;
    private final CellRow[] rows;
    private final PublishedAmounts<AEKey> amounts;
    private InfinityStockOwnerMap.Observation version;

    private ResidentInfinityRows(InfinityStockOwnerMap<?, ?> source,
            InfinityStockOwnerMap.Observation version, int capacity, CellRow[] rows, PublishedAmounts<AEKey> amounts) {
        this.source = source;
        this.capacity = capacity;
        this.rows = rows;
        this.amounts = amounts;
        this.version = version;
    }

    static ResidentInfinityRows seed(InfinityStockOwnerMap<?, ?> source, KeyCounter target,
            InfinityStockOwnerMap.Observation observed, Object[] keys, Object[] values, int capacity, int count) {
        if (TABLE_KEYS == null || TABLE_GROUPS == null || TABLE_CAPACITY == null || TABLE_MASK == null
                || keys.length != capacity + 1 || values.length != keys.length
                || !((Object) target instanceof FilteredStockMerge.Counter counter)) return null;
        var groups = counter.aco$storageGroups();
        if (groups == null || groups.getClass() != Reference2ObjectOpenHashMap.class) return null;
        var amounts = new PublishedAmounts<AEKey>(observed);
        var rows = new CellRow[count];
        int index = 0;
        for (int slot = capacity - 1; slot >= 0; slot--) {
            if (keys[slot] == null) continue;
            if (!(keys[slot] instanceof AEKey key) || values[slot] == null || values[slot].getClass() != BigInteger.class
                    || index == count) return null;
            // AppMek's wrapped chemical stack may change its primary outside the owner map. Let its
            // original row run at its exact position. Known neighbours can resume after the callback.
            boolean plain = (key.getClass() == AEItemKey.class || key.getClass() == AEFluidKey.class)
                    && ResidentStockOwners.plainKey(key.getClass());
            PublishedAmounts.Amount amount = plain ? amounts.add(key, (BigInteger) values[slot]) : null;
            if (plain && amount == null) return null;
            rows[index++] = new CellRow(key, plain ? key.getPrimaryKey() : null,
                    plain ? HashCommon.mix(key.hashCode()) : 0, slot, amount);
        }
        return index == count && source.observe() == observed
                ? new ResidentInfinityRows(source, observed, capacity, rows, amounts) : null;
    }

    private boolean advance(InfinityStockOwnerMap.Observation current) {
        if (current == version) return true;
        if (!current.retainsLayout(version)) return false;
        var changes = current.exactChangesSince(version);
        if (changes == null) return false;
        List<PublishedAmounts.Change<AEKey>> journal = List.of();
        if (!changes.isEmpty()) {
            journal = new ArrayList<>(changes.size());
            for (var change : changes) {
                // Only the ordinary rows consume the mirrored quantity. Chemical rows
                // continue to read the native value at their original iterator position.
                if (!ResidentStockOwners.plainKey(change.key().getClass())) continue;
                var key = source.residentRepresentative(change.key(), change.after());
                if (key == null) return false;
                journal.add(new PublishedAmounts.Change<>(key, change.before(), change.after()));
            }
        }
        if (!source.residentStillPublished(current) || !amounts.update(version, current, journal)) return false;
        version = current;
        return true;
    }

    private static final class CellRow {
        final AEKey key;
        final Object primary;
        final int mixed, sourceSlot;
        final PublishedAmounts.Amount amount;
        int groupSlot = -1;
        Object group;
        FilteredStockMerge.Records physical;

        CellRow(AEKey key, Object primary, int mixed, int sourceSlot, PublishedAmounts.Amount amount) {
            this.key = key;
            this.primary = primary;
            this.mixed = mixed;
            this.sourceSlot = sourceSlot;
            this.amount = amount;
        }

        /** Slot and record hints are valid for one destination table only. */
        void forget() {
            groupSlot = -1;
            group = null;
            physical = null;
        }

        boolean apply(Object[] keys, Object[] groups, boolean retainHints) {
            if (primary == null) return false;
            int slot = retainHints ? groupSlot : -1;
            int mask = keys.length - 2;
            if (slot < 0 || slot > mask || keys[slot] != primary) {
                slot = HashCommon.mix(System.identityHashCode(primary)) & mask;
                while (keys[slot] != primary) {
                    if (keys[slot] == null) return false;
                    slot = slot + 1 & mask;
                }
                if (retainHints) groupSlot = slot;
            }
            Object live = groups[slot];
            var destination = retainHints && live == group ? physical : null;
            if (destination == null) {
                if (retainHints) {
                    group = live;
                    physical = null;
                }
                if (!(live instanceof FilteredStockMerge.Group nativeGroup)) return false;
                var records = nativeGroup.aco$plainListingRecords();
                if (!(records instanceof Object2LongOpenHashMap<?>) || records.getClass().getSuperclass() != Object2LongOpenHashMap.class
                        || !records.getClass().getName().equals(MAP)
                        || records.getClass().getClassLoader() != KeyCounter.class.getClassLoader()) return false;
                destination = records;
                if (retainHints) physical = records;
            }
            return destination.aco$projectResidentRow(key, mixed, amount.projected(), amount.wide());
        }
    }

    private ObjectIterator<Object2ObjectMap.Entry<AEKey, BigInteger>> cursor(InfinityStockOwnerMap.Observation current,
            NativeStockCounterAccess access, Reference2ObjectOpenHashMap<?, ?> groups, boolean retainDestinationHints) {
        if (retainDestinationHints && hintGroups != groups) {
            // A different listing counter never inherits slot/record hints.
            for (CellRow row : rows) row.forget();
            hintGroups = groups;
        }
        return new ObjectIterator<>() {
            int index;
            boolean afterNative, ready;
            Object[] keys, counters;
            final InfinitySourceRows.Row next = new InfinitySourceRows.Row();
            ObjectIterator<Object2ObjectMap.Entry<AEKey, BigInteger>> tail;

            private boolean tables() {
                try {
                    keys = (Object[]) TABLE_KEYS.get(groups);
                    counters = (Object[]) TABLE_GROUPS.get(groups);
                    int capacity = TABLE_CAPACITY.getInt(groups);
                    return capacity >= 2 && (capacity & (capacity - 1)) == 0 && TABLE_MASK.getInt(groups) == capacity - 1
                            && keys != null && keys.length == capacity + 1 && counters != null && counters.length == keys.length;
                } catch (IllegalAccessException | RuntimeException unknown) {
                    return false;
                }
            }

            @Override public boolean hasNext() {
                if (ready) return true;
                if (tail != null) return tail.hasNext();
                while (index < rows.length) {
                    // This volatile read is the source-value observation for an otherwise pure row.
                    // The next row after a foreign invalidation must reacquire the original iterator.
                    boolean revoked = source.residentRevoked();
                    if (revoked || (keys == null || afterNative) && (!source.residentStillPublished(current) || !tables())) {
                        int before = index == 0 ? capacity : rows[index - 1].sourceSlot;
                        tail = new ExtendedAePlusStockIterator(source.nativeSourceSuffix(before, rows.length - index), access);
                        return tail.hasNext();
                    }
                    afterNative = false;
                    CellRow row = rows[index++];
                    if (row.apply(keys, counters, retainDestinationHints)) continue;
                    // Native delivery may touch either table, replace a chemical identity, or re-enter.
                    // Fetch its value at this position from the original live source slots, just as fastutil does.
                    BigInteger quantity = (BigInteger) source.residentValueAt(row.sourceSlot);
                    afterNative = true;
                    if (quantity != null && quantity.getClass() == BigInteger.class && quantity.bitLength() <= 63
                            && quantity.signum() > 0 && access.aco$tryAddPositiveStoredAmount(row.key, quantity.longValue())) continue;
                    next.read(row.key, quantity);
                    ready = true;
                    return true;
                }
                return false;
            }

            @Override public Object2ObjectMap.Entry<AEKey, BigInteger> next() {
                if (!hasNext()) throw new NoSuchElementException();
                if (tail != null) return tail.next();
                ready = false;
                afterNative = true;
                return next;
            }
        };
    }
}
