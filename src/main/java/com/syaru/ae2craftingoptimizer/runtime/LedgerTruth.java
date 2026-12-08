package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import com.syaru.ae2craftingoptimizer.api.InfinityCellView;
import com.syaru.ae2craftingoptimizer.api.MountTable;
import com.syaru.ae2craftingoptimizer.api.TrackedCell;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import java.math.BigInteger;
import java.util.List;
import java.util.Map;

/**
 * Diagnostics only: the exact network sum per key, computed without any ledger state. An infinity
 * cell that its mount lists unchanged contributes its raw BigInteger rows through the cell's own
 * uncached lookup; every other mount contributes a fresh listing of its own as 64-bit values.
 */
final class LedgerTruth {
    private LedgerTruth() {
    }

    static Map<AEKey, BigInteger> of(MountTable table) {
        Map<AEKey, BigInteger> truth = new Object2ObjectOpenHashMap<>();
        for (List<MEStorage> priority : table.aco$mounts().values()) {
            for (MEStorage mount : priority) {
                add(truth, mount);
            }
        }
        return truth;
    }

    private static void add(Map<AEKey, BigInteger> truth, MEStorage mount) {
        TrackedCell cell = CellBinding.trackedCell(mount);
        if (cell instanceof InfinityCellView infinity && !ForeignMixins.ledgerVetoed(cell.getClass())) {
            addRaw(truth, infinity);
        } else {
            addListing(truth, mount);
        }
    }

    private static void addRaw(Map<AEKey, BigInteger> truth, InfinityCellView cell) {
        for (Map.Entry<AEKey, BigInteger> row : cell.aco$uncachedRows().entrySet()) {
            if (row.getValue().signum() > 0) {
                truth.merge(row.getKey(), row.getValue(), BigInteger::add);
            }
        }
    }

    private static void addListing(Map<AEKey, BigInteger> truth, MEStorage mount) {
        KeyCounter listing = new KeyCounter();
        mount.getAvailableStacks(listing);
        for (Object2LongMap.Entry<AEKey> row : listing) {
            if (row.getLongValue() != 0) {
                truth.merge(row.getKey(), BigInteger.valueOf(row.getLongValue()), BigInteger::add);
            }
        }
    }
}
