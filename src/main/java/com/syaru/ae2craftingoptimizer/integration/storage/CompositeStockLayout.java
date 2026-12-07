package com.syaru.ae2craftingoptimizer.integration.storage;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.KeyCounter;
import appeng.me.storage.CompositeStorage;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import com.syaru.ae2craftingoptimizer.optimization.VerifiedChemicalKey;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectMaps;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The order and representative keys of an already rebuilt CompositeStorage buffer. */
public final class CompositeStockLayout {
    private static final String ACO = "ae2_crafting_optimizer.mixins.json:";
    private static final String CACHE = "appeng.me.storage.CompositeStorage$InventoryCache";
    private static final String ITEM = "appeng.me.storage.ExternalStorageFacade$ItemHandlerFacade";
    private static final String FLUID = "appeng.me.storage.ExternalStorageFacade$FluidHandlerFacade";
    private static final String CHEMICAL = "me.ramidzkh.mekae2.ae2.stack.ChemicalHandlerFacade";
    private static final String FUZZY_VARIANTS = "appeng.api.stacks.VariantCounter$FuzzyVariantMap";

    private static final class Owners {
        static final boolean CACHE_READ = pinned(CACHE,
                "86ab4ffafbf012f7c760d7f470e1ab7870fd4b48acd9875ded3aa9e0aab46893",
                Set.of(ACO + "CompositeStorageInventoryCacheMixin"), Set.of(ACO + "CompositeStorageInventoryCacheMixin"))
                && pinned(CompositeStorage.class.getName(),
                "8823a1827bd0dfddb3c7093e15f614864d9838688c842f0ea9279f62984218c9",
                Set.of(ACO + "CompositeStoragePublicationMixin"),
                Set.of(ACO + "CompositeStoragePublicationMixin", ACO + "ReceiptCompositeMixin"));

        private static final ClassValue<Boolean> CHILD = new ClassValue<>() {
            @Override protected Boolean computeValue(Class<?> owner) {
                if (owner.getClassLoader() != KeyCounter.class.getClassLoader()) return false;
                return switch (owner.getName()) {
                    case ITEM -> pinned(ITEM, "55ea16ed708faa41b8e53a78e64507deb062f0859ffa5d6b93e98062f7140f65",
                            Set.of(), Set.of(ACO + "ReceiptItemFacadeMixin"));
                    case FLUID -> pinned(FLUID, "62e5fa3ff03323d61c665304e6f5cd309d913d3198b3ddcf20de0473d7c56ada",
                            Set.of(), Set.of(ACO + "ExternalFluidStorageSimulationMixin"));
                    // The native facade passes no reference to the counter to its handlers.
                    case CHEMICAL -> pinned(CHEMICAL, "ec09e0f68195bc25c2429c5913a3be5efce61463904af61dd02c9ee77b97ddaa",
                            Set.of(), Set.of());
                    default -> false;
                };
            }
        };

        private static boolean pinned(String name, String sha, Set<String> required, Set<String> allowed) {
            return StorageWatcherSparseProof.matches(KeyCounter.class.getClassLoader(), Map.of(name, sha))
                    && ScopedTransformOwners.matchesPhysical(name, required, allowed);
        }
    }

    public static boolean ownsRead() {
        return Owners.CACHE_READ && FilteredStockMerge.nativeOwners();
    }

    /** These readers never hand the destination counter to the external item or fluid handler. */
    public static boolean ownsChild(Class<?> owner) {
        return Owners.CHILD.get(owner);
    }

    private record Group(Object primary, int capacity, List<AEKey> keys) {}
    private record ChemicalRow(AEKey key, Object primary) {}
    /** A one-row open table has no internal order, so its capacity is not part of the layout. */
    private static final int SINGLE_VARIANT = -2;
    private static final int SORTED_VARIANTS = -3;
    private final List<Group> groups;
    private final List<ChemicalRow> chemicals;

    private static final class FreshPrimaryTable {
        private static final boolean PINNED = StorageWatcherSparseProof.matches(KeyCounter.class.getClassLoader(), Map.of(
                Reference2ObjectOpenHashMap.class.getName(),
                "e78caa1a40b973fadeced8b78703135d49f993567ef48dcc5e093711003c3fa9"));
    }

    /** Primary-group order in the empty KeyCounter populated by CompositeStorage.getAvailableKeys. */
    public static final class PrimaryOrder {
        private final List<Object> insertionOrder;
        private final IdentityHashMap<Object, Integer> ranks;

        private PrimaryOrder(List<Object> insertionOrder, IdentityHashMap<Object, Integer> ranks) {
            this.insertionOrder = insertionOrder;
            this.ranks = ranks;
        }

        private boolean matches(Reference2ObjectOpenHashMap<?, ?> groups) {
            if (groups.size() != insertionOrder.size()) return false;
            var entries = Reference2ObjectMaps.fastIterator(groups);
            int index = 0;
            while (entries.hasNext()) {
                if (entries.next().getKey() != insertionOrder.get(index++)) return false;
            }
            return true;
        }
    }

    private CompositeStockLayout(List<Group> groups, List<ChemicalRow> chemicals) {
        this.groups = groups;
        this.chemicals = chemicals;
    }

    public static CompositeStockLayout capture(KeyCounter current, CompositeStockLayout previous) {
        if (current.getClass() != KeyCounter.class || !((Object) current instanceof FilteredStockMerge.Counter counter)
                || !(counter.aco$storageGroups() instanceof Reference2ObjectOpenHashMap<?, ?> nativeGroups)) {
            return decline("counter");
        }
        if (previous != null && previous.matches(nativeGroups)) return previous;
        var groups = new ArrayList<Group>(nativeGroups.size());
        var chemicals = new ArrayList<ChemicalRow>();
        var entries = Reference2ObjectMaps.fastIterator(nativeGroups);
        while (entries.hasNext()) {
            var entry = entries.next();
            Object primary = entry.getKey();
            if (primary == null) return decline("primary");
            var records = records(entry.getValue());
            var sorted = records == null ? sortedRows(entry.getValue()) : null;
            if (records == null && sorted == null) return decline(recordsDecline(entry.getValue()));
            // Only multi-row open tables can reorder their variants on a capacity change.
            int capacity = sorted != null ? SORTED_VARIANTS
                    : records.size() == 1 ? SINGLE_VARIANT : StableVariantRanks.openCapacity(records);
            if (capacity == -1) return decline("capacity");
            var keys = new ArrayList<AEKey>(records == null ? 4 : records.size());
            var rows = sorted != null ? sorted.iterator() : records.object2LongEntrySet().fastIterator();
            while (rows.hasNext()) {
                if (!(rows.next() instanceof Object2LongMap.Entry<?> row)) return decline("rowType");
                var key = rowKey(row, primary);
                if (key == null) return decline(rowDecline(row, primary));
                if (sorted != null && !certifiedItem(key)) return decline("sortedKeyType");
                keys.add(key);
                if (!certifiedItem(key) && !StorageBusNetworkTotals.plainPreciseKey(key)) {
                    chemicals.add(new ChemicalRow(key, primary));
                }
            }
            groups.add(new Group(primary, capacity, keys));
        }
        return new CompositeStockLayout(groups, List.copyOf(chemicals));
    }

    private boolean matches(Reference2ObjectOpenHashMap<?, ?> nativeGroups) {
        if (nativeGroups.size() != groups.size() || !chemicalIdentitiesStillMatch()) return false;
        int index = 0;
        var entries = Reference2ObjectMaps.fastIterator(nativeGroups);
        while (entries.hasNext()) {
            var entry = entries.next();
            var prior = groups.get(index++);
            if (entry.getKey() != prior.primary()) return false;
            if (prior.capacity() == SORTED_VARIANTS) {
                var sorted = sortedRows(entry.getValue());
                if (sorted == null || !sameSortedRows(sorted, prior.keys())) return false;
                continue;
            }
            var records = records(entry.getValue());
            if (records == null || records.size() != prior.keys().size()
                    || prior.capacity() != SINGLE_VARIANT
                    && StableVariantRanks.openCapacity(records) != prior.capacity()) return false;
            int rowIndex = 0;
            var rows = records.object2LongEntrySet().fastIterator();
            while (rows.hasNext()) {
                var row = rows.next();
                if (row.getKey() != prior.keys().get(rowIndex++) || row.getLongValue() <= 0) return false;
            }
        }
        return true;
    }

    public static BigInteger readAmount(KeyCounter published, AEKey key) {
        if (!StorageBusNetworkTotals.plainPreciseKey(key) && !certifiedItem(key)
                && !VerifiedChemicalKey.matchesStockKey(key)) return BigInteger.ZERO;
        var nativeGroups = nativeGroups(published);
        var sorted = nativeGroups == null ? null : sortedRows(nativeGroups.get(key.getPrimaryKey()));
        if (sorted == null) return BigInteger.valueOf(published.get(key));
        // Native fuzzy lookup may alias keys that are unequal in a recipient's open group.
        // Only a real source row can contribute to that exact key.
        for (Object row : sorted) {
            if (row instanceof Object2LongMap.Entry<?> entry && key.equals(entry.getKey())) {
                return BigInteger.valueOf(entry.getLongValue());
            }
        }
        return BigInteger.ZERO;
    }

    private static Iterable<?> sortedRows(Object value) {
        return value instanceof Iterable<?> rows && value.getClass().getName().equals(FUZZY_VARIANTS)
                && value.getClass().getClassLoader() == KeyCounter.class.getClassLoader()
                && OrderedStockOwners.confirmedSort() ? rows : null;
    }

    private static boolean sameSortedRows(Iterable<?> rows, List<AEKey> keys) {
        int index = 0;
        for (Object row : rows) {
            if (!(row instanceof Object2LongMap.Entry<?> entry) || index == keys.size()
                    || entry.getKey() != keys.get(index++) || entry.getLongValue() <= 0) return false;
        }
        return index == keys.size();
    }

    public boolean chemicalIdentitiesStillMatch() {
        // A foreign reference can empty an AppMek stack without touching this counter.
        for (var chemical : chemicals) {
            if (chemical.key().getPrimaryKey() != chemical.primary()) return false;
        }
        return true;
    }

    public boolean hasPureFilterKeys() {
        for (var group : groups) {
            for (var key : group.keys()) {
                if (!hasPureFilterLookup(key)) return false;
            }
        }
        return true;
    }

    /** The precise filter can read these keys in its private counter without invoking mod callbacks. */
    public static boolean hasPureFilterLookup(AEKey key) {
        return key != null && ((key.getClass() == AEItemKey.class
                || key instanceof AEFluidKey fluid && key.getClass() == AEFluidKey.class && !fluid.hasTag())
                && ResidentStockOwners.plainKey(key.getClass()) || VerifiedChemicalKey.matchesPayload(key));
    }

    /** Returns the source representative for a singleton whitelist, regardless of unrelated group order. */
    public static List<SmallStock.Row> readPreciseRows(KeyCounter published, AEKey filter) {
        return readPreciseRows(published, List.of(filter), null);
    }

    public static PrimaryOrder capturePrimaryOrder(KeyCounter published, PrimaryOrder previous) {
        var groups = nativeGroups(published);
        if (groups == null || !FreshPrimaryTable.PINNED) return null;
        if (previous != null && previous.matches(groups)) return previous;
        var keys = new ArrayList<Object>(groups.size());
        // KeyCounter.addAll inserts these groups, in this order, into a default-capacity
        // identity table. Reinserting only the selected keys would change the native order.
        var copied = new Reference2ObjectOpenHashMap<Object, Boolean>();
        var entries = Reference2ObjectMaps.fastIterator(groups);
        while (entries.hasNext()) {
            Object key = entries.next().getKey();
            if (key == null) return null;
            keys.add(key);
            copied.put(key, Boolean.TRUE);
        }
        var ranks = new IdentityHashMap<Object, Integer>(keys.size());
        for (Object key : copied.keySet()) ranks.put(key, ranks.size());
        return new PrimaryOrder(List.copyOf(keys), ranks);
    }

    /** Returns exact representatives in the order the native temporary counter would visit them. */
    public static List<SmallStock.Row> readPreciseRows(KeyCounter published, List<AEKey> filter, PrimaryOrder order) {
        if (filter.isEmpty() || filter.size() > 32 || filter.size() > 1 && order == null) return null;
        var groups = nativeGroups(published);
        if (groups == null) return null;
        if (filter.size() == 1) return readGroup(groups, filter.get(0));
        var rows = new ArrayList<SmallStock.Row>(filter.size());
        var seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (var key : filter) {
            var selected = readGroup(groups, key);
            if (selected == null) return null;
            Object primary = key.getPrimaryKey();
            if (!seen.add(primary) || !selected.isEmpty() && !order.ranks.containsKey(primary)) return null;
            rows.addAll(selected);
        }
        rows.sort(java.util.Comparator.comparingInt(row -> order.ranks.get(row.primary())));
        return rows;
    }

    private static Reference2ObjectOpenHashMap<?, ?> nativeGroups(KeyCounter published) {
        if (published.getClass() == KeyCounter.class && (Object) published instanceof FilteredStockMerge.Counter counter
                && counter.aco$storageGroups() instanceof Reference2ObjectOpenHashMap<?, ?> groups
                && groups.getClass() == Reference2ObjectOpenHashMap.class) return groups;
        return null;
    }

    private static List<SmallStock.Row> readGroup(Reference2ObjectOpenHashMap<?, ?> groups, AEKey filter) {
        boolean plain = StorageBusNetworkTotals.plainPreciseKey(filter);
        if (!(plain ? hasPureFilterLookup(filter) : VerifiedChemicalKey.matchesDirectDebit(filter))) return null;
        Object primary = filter.getPrimaryKey();
        Object group = groups.get(primary);
        if (group == null) return List.of();
        // A fuzzy group can merge different item variants under its comparator.
        // Leave that representative selection to the native KeyCounter.
        var records = records(group);
        if (records == null) return null;
        var entries = records.object2LongEntrySet().fastIterator();
        while (entries.hasNext()) {
            var entry = entries.next();
            if (!(entry.getKey() instanceof AEKey stored)) return null;
            if (!plain && (!VerifiedChemicalKey.matchesDirectDebit(stored) || stored.getPrimaryKey() != primary)) {
                return null;
            }
            if (filter.equals(stored)) {
                long amount = entry.getLongValue();
                if (!plain && amount == Long.MAX_VALUE) return null;
                var row = SmallStock.row(stored, amount);
                return row == null ? null : List.of(row);
            }
        }
        return List.of();
    }

    public static boolean preciseIdentitiesStillMatch(List<SmallStock.Row> rows) {
        for (int i = 0; i < rows.size(); i++) {
            var row = rows.get(i);
            if (row.key().getPrimaryKey() != row.primary()) return false;
        }
        return true;
    }

    private static Object2LongOpenHashMap<?> records(Object value) {
        if (!(value instanceof FilteredStockMerge.Group group)) return null;
        var records = group.aco$plainListingRecords();
        if (!FilteredStockMerge.isNativeRecord(records)) return null;
        var table = (Object2LongOpenHashMap<?>) records;
        return table.defaultReturnValue() == 0 && !table.isEmpty() ? table : null;
    }

    private static AEKey rowKey(Object2LongMap.Entry<?> row, Object primary) {
        if (!(row.getKey() instanceof AEKey key) || !isPublishedKey(key) || key.getPrimaryKey() != primary
                || row.getLongValue() <= 0) return null;
        return key;
    }

    private static boolean isPublishedKey(AEKey key) {
        return certifiedItem(key)
                || StorageBusNetworkTotals.plainPreciseKey(key) && ResidentStockOwners.plainKey(key.getClass())
                || VerifiedChemicalKey.matchesStockKey(key);
    }

    /**
     * The final AEItemKey class compares item, interned tag and caps by reference and caches its
     * hash at construction, so a tagged lookup in an open variant table runs no mod callback.
     */
    private static boolean certifiedItem(AEKey key) {
        return key != null && key.getClass() == AEItemKey.class && ResidentStockOwners.plainKey(AEItemKey.class);
    }

    private static CompositeStockLayout decline(String reason) {
        if (InfinityRefreshTrace.TICKS > 0) InfinityRefreshTrace.count("composite.capture." + reason, 1);
        return null;
    }

    private static String recordsDecline(Object value) {
        if (!(value instanceof FilteredStockMerge.Group group)) return "group";
        return FilteredStockMerge.isNativeRecord(group.aco$plainListingRecords()) ? "emptyRecords" : "sortedOrForeignRecords";
    }

    private static String rowDecline(Object2LongMap.Entry<?> row, Object primary) {
        if (!(row.getKey() instanceof AEKey key)) return "rowType";
        if (!isPublishedKey(key)) return "keyType";
        return key.getPrimaryKey() != primary ? "rowPrimary" : "rowAmount";
    }
}
