package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.stacks.AEKey;

/**
 * A CPU logic that keeps what the network could not take back in its own inventory, as AE2's logic keeps what its
 * {@code storeItems} could not insert: the logic then offers it to the network again every tick it is active, shows it
 * in its menu and saves it with the CPU. Implemented for AE2's crafting CPU logic.
 */
public interface HeldReturns {
    /** Keeps {@code amount} (positive) of {@code key} in the logic's inventory. */
    void aco$keepUnstored(AEKey key, long amount);
}
