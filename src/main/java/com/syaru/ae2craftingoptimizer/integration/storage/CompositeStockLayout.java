package com.syaru.ae2craftingoptimizer.integration.storage;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.me.storage.CompositeStorage;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import com.syaru.ae2craftingoptimizer.optimization.OrderedItemExtraction;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The ordinary long contribution of an already rebuilt CompositeStorage buffer. */
public final class CompositeStockLayout {
    private static final String ACO = "ae2_crafting_optimizer.mixins.json:";
    private static final String CACHE = "appeng.me.storage.CompositeStorage$InventoryCache";
    private static final String ITEM = "appeng.me.storage.ExternalStorageFacade$ItemHandlerFacade";
    private static final String FLUID = "appeng.me.storage.ExternalStorageFacade$FluidHandlerFacade";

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
    private final List<Group> groups;
    private final Object2LongOpenHashMap<AEKey> amounts;

    private CompositeStockLayout(List<Group> groups, Object2LongOpenHashMap<AEKey> amounts) {
        this.groups = groups;
        this.amounts = amounts;
    }

    public static CompositeStockLayout capture(KeyCounter current) {
        if (current.getClass() != KeyCounter.class || !((Object) current instanceof FilteredStockMerge.Counter counter)
                || !(counter.aco$storageGroups() instanceof Reference2ObjectOpenHashMap<?, ?>)) return null;
        var groups = new ArrayList<Group>();
        var amounts = new Object2LongOpenHashMap<AEKey>();
        for (var entry : counter.aco$storageGroups().entrySet()) {
            Object primary = entry.getKey();
            if (primary == null || !(entry.getValue() instanceof FilteredStockMerge.Group group)) return null;
            Object nativeRecords = group.aco$plainListingRecords();
            if (!OrderedItemExtraction.stockClass(nativeRecords)) return null;
            var records = (Object2LongOpenHashMap<?>) nativeRecords;
            int capacity = StableVariantRanks.openCapacity(records);
            if (capacity < 0 || records.defaultReturnValue() != 0 || records.isEmpty()) return null;
            var keys = new ArrayList<AEKey>(records.size());
            for (var row : records.object2LongEntrySet()) {
                if (!(row.getKey() instanceof AEKey key) || !StorageBusNetworkTotals.plainPreciseKey(key)
                        || !ResidentStockOwners.plainKey(key.getClass()) || key.getPrimaryKey() != primary
                        || row.getLongValue() <= 0 || amounts.put(key, row.getLongValue()) != 0) return null;
                keys.add(key);
            }
            groups.add(new Group(primary, capacity, keys));
        }
        return new CompositeStockLayout(groups, amounts);
    }

    public boolean retains(CompositeStockLayout previous) {
        if (previous == null || previous.groups.size() != groups.size()) return false;
        for (int index = 0; index < groups.size(); index++) {
            var current = groups.get(index);
            var prior = previous.groups.get(index);
            if (current.primary() != prior.primary() || current.capacity() != prior.capacity()
                    || current.keys().size() != prior.keys().size()) return false;
            for (int row = 0; row < current.keys().size(); row++) {
                if (current.keys().get(row) != prior.keys().get(row)) return false;
            }
        }
        return true;
    }

    public BigInteger amount(AEKey key) {
        return BigInteger.valueOf(amounts.getLong(key));
    }
}
