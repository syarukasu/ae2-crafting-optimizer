package com.syaru.ae2craftingoptimizer.unified.front;

import com.syaru.ae2craftingoptimizer.unified.returns.ReturnStores;

/**
 * One server tick as the running mod schedules it, for fixtures without AE2's tick handler: every
 * registered CPU's logic ticks ({@link UnifiedTicker#tickHost}, in registration order), then the end of the
 * server tick parks or drops the CPUs on no grid and retries the automatic returns.
 */
public final class FixtureTicks {
    private FixtureTicks() {
    }

    public static void serverTick(long serverTick) {
        for (UnifiedHost host : UnifiedTicker.registered()) {
            UnifiedTicker.tickHost(host, serverTick);
        }
        UnifiedTicker.sweep();
        ReturnStores.retry(serverTick);
    }
}
