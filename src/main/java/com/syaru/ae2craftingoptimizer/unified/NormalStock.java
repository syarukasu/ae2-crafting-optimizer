package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.networking.storage.IStorageService;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.core.AEConfig;
import it.unimi.dsi.fastutil.objects.Object2LongMap;

/**
 * How a normal order reads the network, as AE2's {@code NetworkCraftingSimulationState} reads it for the order's
 * requester: nothing at all without an action source (every input then crafted or missing), what each key of the cached
 * inventory would give that source ({@code SIMULATE}) where AE2's config asks for simulated extraction, else the cached
 * inventory as it is. Read on the server thread, once per snapshot, as AE2 reads it once per calculation.
 *
 * @param craftLess whether the order is AE2's {@code CRAFT_LESS}
 * @param source the requester's action source, or null
 */
public record NormalStock(boolean craftLess, IActionSource source) {
    /** The stock the order plans on (server thread). */
    KeyCounter read(IGrid grid) {
        return source == null ? new KeyCounter() : read(grid, AEConfig.instance().isCraftingSimulatedExtraction());
    }

    /** The stock for a requester with an action source, by simulated extraction per key or the cached inventory. */
    KeyCounter read(IGrid grid, boolean simulatedExtraction) {
        IStorageService storage = grid.getStorageService();
        if (!simulatedExtraction) {
            return storage.getCachedInventory();
        }
        KeyCounter simulated = new KeyCounter();
        for (Object2LongMap.Entry<AEKey> stack : storage.getCachedInventory()) {
            long amount = storage.getInventory().extract(stack.getKey(), stack.getLongValue(), Actionable.SIMULATE,
                    source);
            if (amount > 0L) {
                simulated.add(stack.getKey(), amount);
            }
        }
        return simulated;
    }
}
