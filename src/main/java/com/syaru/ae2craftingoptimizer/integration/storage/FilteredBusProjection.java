package com.syaru.ae2craftingoptimizer.integration.storage;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.optimization.VerifiedChemicalKey;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.IdentityHashMap;
import java.util.List;

/** Advances an already verified precise view without replaying the delegate's entire listing. */
record FilteredBusProjection(
        StorageBusReadSet<AEKey> observed, List<AEKey> filter, List<StorageBusNetworkTotals.Amount> rows) {
    private static final BigInteger MAX = BigInteger.valueOf(Long.MAX_VALUE);

    FilteredBusProjection advance(StorageBusReadSet<AEKey> current) {
        if (!current.hasExactAmounts() || !current.stayedPublished()) return null;
        if (current.followsUnchanged(observed)) return new FilteredBusProjection(current, filter, rows);
        var retained = new IdentityHashMap<Object, Integer>();
        for (var key : filter) retained.put(key.getPrimaryKey(), -1);
        for (int i = 0; i < rows.size(); i++) retained.put(rows.get(i).key().getPrimaryKey(), i);

        var dirty = new BitSet(rows.size());
        if (!current.collectChangesSince(observed, change -> {
            AEKey key = change.key();
            if (!knownKey(key)) return false;
            var index = retained.get(key.getPrimaryKey());
            if (index == null) return true;
            // A new visible row, another variant in this group, or a changed mount's
            // membership can change the native representative or order.
            if (index < 0 || change.before() <= 0 || change.after() <= 0) return false;
            AEKey representative = rows.get(index).key();
            if (key.getClass() != representative.getClass() || !representative.equals(key)) return false;
            dirty.set(index);
            return true;
        })) return advanceSingleFilterAfterLayoutChange(current);
        if (dirty.isEmpty()) return current.stayedPublished() ? new FilteredBusProjection(current, filter, rows) : null;

        var updated = new ArrayList<>(rows);
        for (int index = dirty.nextSetBit(0); index >= 0; index = dirty.nextSetBit(index + 1)) {
            var row = rows.get(index);
            var amount = current.exactAmount(row.key());
            if (amount.signum() <= 0) return null;
            updated.set(index, new StorageBusNetworkTotals.Amount(row.key(), amount.min(MAX).longValueExact(), row.index()));
        }
        return current.stayedPublished() ? new FilteredBusProjection(current, filter, List.copyOf(updated)) : null;
    }

    private FilteredBusProjection advanceSingleFilterAfterLayoutChange(StorageBusReadSet<AEKey> current) {
        if (filter.size() != 1 || !StorageBusNetworkTotals.plainPreciseKey(filter.get(0))) return null;
        // A one-row filter has no relative iteration order. Unrelated insertions or
        // rehashes may move its slot without replacing the first contributing key.
        Object primary = filter.get(0).getPrimaryKey();
        if (!current.retainsMembership(observed,
                key -> !knownKey(key) || key.getPrimaryKey() == primary)) return null;
        var key = rows.isEmpty() ? filter.get(0) : rows.get(0).key();
        var amount = current.exactAmount(key);
        if (!current.stayedPublished()) return null;
        if (rows.isEmpty()) return amount.signum() == 0 ? new FilteredBusProjection(current, filter, rows) : null;
        if (amount.signum() <= 0) return null;
        var row = rows.get(0);
        long shown = amount.min(MAX).longValueExact();
        return new FilteredBusProjection(current, filter, shown == row.amount() ? rows
                : List.of(new StorageBusNetworkTotals.Amount(row.key(), shown, row.index())));
    }

    static boolean knownKey(AEKey key) {
        return key.getClass() == AEItemKey.class || key.getClass() == AEFluidKey.class || VerifiedChemicalKey.matches(key);
    }
}
