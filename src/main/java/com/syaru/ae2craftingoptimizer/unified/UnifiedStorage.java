package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.storage.MEStorage;
import appeng.api.storage.StorageHelper;
import com.syaru.ae2craftingoptimizer.runtime.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.job.InventoryReturnSink;
import java.math.BigInteger;

/**
 * Exact amounts against AE2's long storage API, in bounded steps: at most {@link #MAX_CALLS} long
 * calls per key and use, the rest staying where it was (leftovers, owed) for later ticks. This keeps a
 * {@code 10^1024} return or draw from ever stalling a tick.
 */
public final class UnifiedStorage implements InventoryReturnSink {
    /** Long storage calls per key and use. */
    static final int MAX_CALLS = 64;
    /** A job's held amount below which owed items are drawn. */
    static final long LOW_WATER = 1L << 40;
    /** The most drawn per key and tick. */
    static final long DRAW = 1L << 62;

    private final IGrid grid;
    private final IActionSource src;
    private final BigCountTable leftovers;

    /** Returns into {@code grid}'s storage; what it cannot take joins {@code leftovers}. */
    public UnifiedStorage(IGrid grid, IActionSource src, BigCountTable leftovers) {
        this.grid = grid;
        this.src = src;
        this.leftovers = leftovers;
    }

    @Override
    public void returnToNetwork(int keyId, BigInteger amount) {
        AEKey key = KeyIndex.GLOBAL.key(keyId);
        BigInteger rest = key == null || grid == null ? amount
                : insert(grid.getStorageService().getInventory(), key, amount, src);
        if (rest.signum() > 0) {
            leftovers.addBig(keyId, rest);
        }
    }

    /** Stores what it can of the leftovers. */
    public void retryLeftovers() {
        if (grid == null || leftovers.nonZeroCount() == 0) {
            return;
        }
        MEStorage inventory = grid.getStorageService().getInventory();
        leftovers.forEachNonZero(id -> {
            AEKey key = KeyIndex.GLOBAL.key(id);
            if (key != null) {
                leftovers.setExact(id, insert(inventory, key, leftovers.getBig(id), src));
            }
        });
    }

    /** Draws owed items into {@code held} for each key that runs low. */
    public void draw(BigCountTable owed, BigCountTable held) {
        if (grid == null || owed.nonZeroCount() == 0) {
            return;
        }
        MEStorage inventory = grid.getStorageService().getInventory();
        owed.forEachNonZero(id -> {
            AEKey key = KeyIndex.GLOBAL.key(id);
            if (key != null && held.getLongClamped(id) < LOW_WATER) {
                long want = AmountMath.minBigAndLong(owed.getBig(id), DRAW);
                long got = StorageHelper.poweredExtraction(grid.getEnergyService(), inventory, key, want, src);
                owed.subtractUpToLong(id, got);
                held.addLong(id, got);
            }
        });
    }

    /** Inserts up to {@code amount}; returns what was not stored. */
    static BigInteger insert(MEStorage inventory, AEKey key, BigInteger amount, IActionSource src) {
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
