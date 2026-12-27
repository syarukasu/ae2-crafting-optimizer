package com.syaru.ae2craftingoptimizer.unified.plan;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.networking.storage.IStorageService;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.core.AEConfig;
import com.syaru.ae2craftingoptimizer.big.BigStock;
import com.syaru.ae2craftingoptimizer.unified.returns.HeldStock;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import java.math.BigInteger;

/**
 * How a normal order reads the network, as AE2's {@code NetworkCraftingSimulationState} reads it for the order's
 * requester: nothing at all without an action source (every input then crafted or missing), what each key of the cached
 * inventory would give that source ({@code SIMULATE}) where AE2's config asks for simulated extraction, else the cached
 * inventory as it is. Read on the server thread, once per snapshot, as AE2 reads it once per calculation.
 *
 * A key the network was found to give the requester less of than its cached amount ({@link UsedStockCheck}) is read at
 * most at its cap, so that the order planned again counts only on what the job could extract.
 *
 * @param craftLess whether the order is AE2's {@code CRAFT_LESS}
 * @param source the requester's action source, or null
 * What is held for an order that is starting ({@link StartHolds}) is no longer in the network, but the order's to use: it is
 * counted beside it.
 *
 * @param caps the most of a key the snapshot counts, or null for none
 * @param held what is held for the order beside the network's stock, or null
 */
public record NormalStock(boolean craftLess, IActionSource source, Object2LongMap<AEKey> caps, HeldStock held) {
    /** A stock with nothing held. */
    public NormalStock(boolean craftLess, IActionSource source, Object2LongMap<AEKey> caps) {
        this(craftLess, source, caps, null);
    }

    /** A stock with no caps. */
    public NormalStock(boolean craftLess, IActionSource source) {
        this(craftLess, source, null);
    }

    /** Adds what is held to the snapshot, then caps its amounts of the capped keys (before it is planned on). */
    void cap(BigStock stock) {
        if (held != null) {
            held.forEach(stock::add);
        }
        if (caps == null) {
            return;
        }
        for (Object2LongMap.Entry<AEKey> entry : caps.object2LongEntrySet()) {
            stock.cap(entry.getKey(), BigInteger.valueOf(entry.getLongValue()));
        }
    }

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
