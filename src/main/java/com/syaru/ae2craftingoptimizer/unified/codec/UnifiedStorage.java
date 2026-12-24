package com.syaru.ae2craftingoptimizer.unified.codec;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.storage.MEStorage;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.job.InventoryReturnSink;
import java.math.BigInteger;

/**
 * Exact amounts back into AE2's long storage API, in bounded steps: at most {@link #MAX_CALLS} long
 * calls per key and use, the rest staying where it was (a job's leftovers, then the
 * {@code ReturnStore}). This keeps a {@code 10^1024} return from ever stalling a tick.
 */
public final class UnifiedStorage implements InventoryReturnSink {
    /** Long storage calls per key and use. */
    static final int MAX_CALLS = 64;

    private final IGrid grid;
    private final IActionSource src;
    private final BigCountTable leftovers;

    /** Returns into {@code grid}'s storage; what it cannot take joins {@code leftovers}. */
    public UnifiedStorage(IGrid grid, IActionSource src, BigCountTable leftovers) {
        this.grid = grid;
        this.src = src;
        this.leftovers = leftovers;
    }

    /**
     * Stores what the network takes and keeps the rest in the leftovers, which {@code UnifiedJobs.end}
     * moves to the {@code ReturnStore}: the whole amount is this sink's from now on.
     */
    @Override
    public BigInteger returnToNetwork(int keyId, BigInteger amount) {
        AEKey key = KeyIndex.GLOBAL.keyOf(keyId);
        BigInteger rest = key == null || grid == null ? amount
                : insert(grid.getStorageService().getInventory(), key, amount, src);
        if (rest.signum() > 0) {
            leftovers.addBig(keyId, rest);
        }
        return amount;
    }

    /** Inserts up to {@code amount}; returns what was not stored. */
    public static BigInteger insert(MEStorage inventory, AEKey key, BigInteger amount, IActionSource src) {
        BigInteger rest = amount;
        for (int call = 0; call < MAX_CALLS && rest.signum() > 0; call++) {
            long chunk = AmountMath.minBigAndLong(rest, Long.MAX_VALUE);
            long stored = inventory.insert(key, chunk, Actionable.MODULATE, src);
            rest = rest.subtract(BigInteger.valueOf(stored));
            if (stored < chunk) {
                break;
            }
        }
        return rest;
    }
}
