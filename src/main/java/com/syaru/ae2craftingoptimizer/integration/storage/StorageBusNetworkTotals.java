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
            if (!isStockKey(key) || entry.getLongValue() == 0 || !groups.add(key.getPrimaryKey())) {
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
        if (!current.collectChangesSince(appliedMounts, change -> {
            if (!isStockKey(change.key())) return false;
            changes.merge(change.key(), change.after() - change.before(), Long::sum);
            return true;
        })) {
            return false;
        }
        for (var change : changes.entrySet()) {
            long before = totals.get(change.getKey());
            // Match AE2 long arithmetic, including overflow. When a key enters or leaves the
            // index, perform the native rebuild to reproduce insertion and removal order.
            long after = before + change.getValue();
            if (before == 0L || after == 0L) {
                return false;
            }
            change.setValue(after);
        }
        changes.forEach(totals::set);
        target.addAll(totals);
        appliedMounts = current;
        return true;
    }

    private static boolean isStockKey(AEKey key) {
        return key.getClass() == AEItemKey.class || key.getClass() == AEFluidKey.class;
    }
}
