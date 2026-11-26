package com.syaru.ae2craftingoptimizer.integration.storage;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.access.KeyCounterPrimaryGroupsAccess;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

/** Owns the derived long network total for unchanged KeyCounter index topology. */
public final class StorageBusNetworkTotals {
    private final KeyCounter totals = new KeyCounter();
    private final Set<Object> primaryKeys;
    private StorageBusReadSet<AEKey> appliedMounts;

    private StorageBusNetworkTotals(KeyCounter seed, StorageBusReadSet<AEKey> appliedMounts,
            Set<Object> primaryKeys) {
        totals.addAll(seed);
        this.appliedMounts = appliedMounts;
        this.primaryKeys = primaryKeys;
    }

    public static StorageBusNetworkTotals capture(KeyCounter seed, StorageBusReadSet<AEKey> appliedMounts) {
        if (!appliedMounts.hasMultipleMounts()) return null;
        Set<Object> groups = Collections.newSetFromMap(new IdentityHashMap<>());
        for (var entry : seed) {
            AEKey key = entry.getKey();
            if (!isStockKey(key) || !isPositiveBounded(entry.getLongValue()) || !groups.add(key.getPrimaryKey())) {
                return null;
            }
        }
        return new StorageBusNetworkTotals(seed, appliedMounts, groups);
    }

    public boolean write(StorageBusReadSet<AEKey> current, KeyCounter target) {
        if (!((Object) target instanceof KeyCounterPrimaryGroupsAccess groups)
                || !target.isEmpty() || !current.stayedPublished()) {
            return false;
        }
        // AE2 clear() preserves its primary index table. With all the groups already present
        // and one variant per group, addAll cannot alter the native listing or watcher order.
        for (Object primaryKey : primaryKeys) {
            if (!groups.aco$hasPrimaryGroup(primaryKey)) {
                return false;
            }
        }
        if (current.followsUnchanged(appliedMounts)) {
            target.addAll(totals);
            appliedMounts = current;
            return true;
        }
        Map<AEKey, Long> changes = new HashMap<>();
        try {
            if (!current.collectChangesSince(appliedMounts, change -> {
                if (!isStockKey(change.key())
                        // A mount can change the representative or order when its membership changes.
                        || !isPositiveBounded(change.before()) || !isPositiveBounded(change.after())) return false;
                changes.merge(change.key(), Math.subtractExact(change.after(), change.before()), Math::addExact);
                return true;
            })) {
                return false;
            }
            for (var change : changes.entrySet()) {
                long before = totals.get(change.getKey());
                long after = Math.addExact(before, change.getValue());
                // A new or removed key can change watcher order. Boundary quantities use
                // AE2's existing collection; the separate BigInteger snapshot owns exact values.
                if (!isPositiveBounded(before) || !isPositiveBounded(after)) {
                    return false;
                }
                change.setValue(after);
            }
        } catch (ArithmeticException overflow) {
            return false;
        }
        changes.forEach(totals::set);
        target.addAll(totals);
        appliedMounts = current;
        return true;
    }

    private static boolean isStockKey(AEKey key) {
        return key.getClass() == AEItemKey.class
                || (key.getClass() == AEFluidKey.class && !((AEFluidKey) key).hasTag());
    }

    private static boolean isPositiveBounded(long amount) {
        return amount > 0 && amount < Long.MAX_VALUE;
    }

}
