package com.syaru.ae2craftingoptimizer.integration.storage;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import appeng.util.prioritylist.PrecisePriorityList;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import org.spongepowered.asm.mixin.Mixins;

/** Advances the private pre-filter listing for an owned Infinity subtree. */
public final class InfinityFilteredStock {
    private static final boolean ENABLED = Boolean.getBoolean("aco.measure.infinityBusDelta");
    private static final BigInteger MAX = BigInteger.valueOf(Long.MAX_VALUE);
    private MEStorage lastDelegate;
    private List<InfinityStockOwnerMap<?, ?>> lastOwners;
    private List<InfinityStockOwnerMap.Observation> lastGenerations;
    private KeyCounter listing;
    private Set<AEKey> filterKeys;
    private List<AEKey> visibleKeys;

    public static boolean enabled() { return ENABLED; }

    public KeyCounter read(MEStorage delegate) {
        var owners = InfinityStorageReadSet.filteredOwners(delegate);
        var generations = observe(owners);
        if (generations != null && delegate == lastDelegate && sameOwners(owners)
                && apply(owners, generations)) {
            lastGenerations = generations;
            return listing;
        }
        forget();
        var nativeListing = delegate.getAvailableStacks();
        if (generations != null && current(generations)) {
            lastDelegate = delegate;
            lastOwners = owners;
            lastGenerations = generations;
            listing = nativeListing;
        }
        return nativeListing;
    }

    private void forget() {
        lastDelegate = null;
        lastOwners = null;
        lastGenerations = null;
        listing = null;
        filterKeys = null;
        visibleKeys = null;
    }

    /** Write the selected rows in the original unfiltered iterator order. */
    public boolean addPreciseWhitelist(Class<?> wrapper, KeyCounter listed, KeyCounter destination,
            PrecisePriorityList partition, Predicate<AEKey> canExtract) {
        if (listed != listing || !FilterOwners.PINNED.get(wrapper) || partition.isEmpty()) return false;
        Set<AEKey> selected = Collections.newSetFromMap(new IdentityHashMap<>());
        for (var key : partition.getItems()) {
            if (partition.isListed(key)) selected.add(key);
        }
        if (selected.isEmpty()) return false;
        if (visibleKeys == null || !selected.equals(filterKeys)) {
            var visible = new ArrayList<AEKey>(selected.size());
            for (var row : listed) {
                var key = row.getKey();
                if (canExtract.test(key)) visible.add(key);
            }
            visibleKeys = visible;
            filterKeys = selected;
        }
        for (var key : visibleKeys) destination.add(key, listed.get(key));
        return true;
    }

    private static final class FilterOwners {
        private static final ClassValue<Boolean> PINNED = new ClassValue<>() {
            @Override protected Boolean computeValue(Class<?> wrapper) {
                try {
                    return Mixins.getMixinsForClass("appeng.util.prioritylist.PrecisePriorityList").isEmpty()
                            && Mixins.getMixinsForClass("appeng.util.prioritylist.IPartitionList").isEmpty()
                            && InfinityStorageReadSet.hasOwnedWrapperReads(wrapper);
                } catch (RuntimeException | LinkageError unavailable) {
                    return false;
                }
            }
        };
    }

    private boolean sameOwners(List<InfinityStockOwnerMap<?, ?>> owners) {
        if (lastOwners == null || lastOwners.size() != owners.size()) return false;
        for (int i = 0; i < owners.size(); ++i) {
            if (owners.get(i) != lastOwners.get(i)) return false;
        }
        return true;
    }

    private boolean apply(List<InfinityStockOwnerMap<?, ?>> owners, List<InfinityStockOwnerMap.Observation> generations) {
        if (lastGenerations.size() != generations.size()) return false;
        LinkedHashSet<AEKey> changedKeys = null;
        for (int i = 0; i < generations.size(); ++i) {
            var generation = generations.get(i);
            var previous = lastGenerations.get(i);
            if (!generation.retainsLayout(previous)) return false;
            var delta = generation.exactChangesSince(previous);
            if (delta == null) return false;
            if (!delta.isEmpty()) {
                if (changedKeys == null) changedKeys = new LinkedHashSet<>();
                for (var row : delta) changedKeys.add(row.key());
            }
        }
        if (changedKeys == null) return current(generations);
        var amounts = new long[changedKeys.size()];
        int index = 0;
        for (var key : changedKeys) {
            long amount = amount(owners, key);
            // This generation can change quantities only. Native construction chooses new member/order.
            if (amount <= 0 || listing.get(key) <= 0) return false;
            amounts[index++] = amount;
        }
        if (!current(generations)) return false;
        index = 0;
        for (var key : changedKeys) listing.set(key, amounts[index++]);
        return true;
    }

    private static boolean current(List<InfinityStockOwnerMap.Observation> generations) {
        return generations.stream().allMatch(value -> value.longDelta().source().latest() == value.longDelta());
    }

    private static List<InfinityStockOwnerMap.Observation> observe(List<InfinityStockOwnerMap<?, ?>> owners) {
        if (owners == null) return null;
        var generations = new ArrayList<InfinityStockOwnerMap.Observation>(owners.size());
        for (var owner : owners) {
            var observation = owner.observe();
            if (observation == null) return null;
            generations.add(observation);
        }
        return generations;
    }

    private static long amount(List<InfinityStockOwnerMap<?, ?>> owners, AEKey key) {
        var exact = BigInteger.ZERO;
        for (var owner : owners) {
            if (owner.get(key) instanceof BigInteger amount) {
                exact = exact.add(amount);
            }
        }
        // Native Infinity cells clamp monotonically while listing positive amounts into this
        // private counter. Re-read exact amounts so a decrease below the clamp is still visible.
        return exact.min(MAX).longValueExact();
    }
}
