package com.syaru.ae2craftingoptimizer.integration.storage;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/** Advances the private pre-filter listing for an owned Infinity subtree. */
public final class InfinityFilteredStock {
    private static final boolean ENABLED = Boolean.getBoolean("aco.measure.infinityBusDelta");
    private static final BigInteger MAX = BigInteger.valueOf(Long.MAX_VALUE);
    private MEStorage lastDelegate;
    private List<InfinityStockOwnerMap<?, ?>> lastOwners;
    private List<InfinityStockOwnerMap.Observation> lastGenerations;
    private KeyCounter listing;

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
            var delta = generations.get(i).exactChangesSince(lastGenerations.get(i));
            if (delta == null) return false;
            if (!delta.isEmpty()) {
                if (changedKeys == null) changedKeys = new LinkedHashSet<>();
                for (var row : delta) changedKeys.add(row.key());
            }
        }
        if (changedKeys == null) return current(generations);
        for (var key : changedKeys) {
            long amount = amount(owners, key);
            // This generation can change quantities only. Native construction chooses new member/order.
            if (amount <= 0 || listing.get(key) <= 0) return false;
            listing.set(key, amount);
        }
        return current(generations);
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
        int contributions = 0;
        for (var owner : owners) {
            if (owner.get(key) instanceof BigInteger amount) {
                exact = exact.add(amount);
                ++contributions;
            }
        }
        if (exact.compareTo(MAX) <= 0) return exact.longValue();
        return contributions == 1 ? Long.MAX_VALUE : -1;
    }
}
