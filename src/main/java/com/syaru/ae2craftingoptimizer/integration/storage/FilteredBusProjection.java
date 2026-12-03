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
        })) return null;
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

    static boolean knownKey(AEKey key) {
        return key.getClass() == AEItemKey.class || key.getClass() == AEFluidKey.class || VerifiedChemicalKey.matches(key);
    }
}
