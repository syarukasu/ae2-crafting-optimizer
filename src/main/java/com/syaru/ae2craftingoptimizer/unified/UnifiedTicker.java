package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.networking.IGrid;
import com.syaru.ae2craftingoptimizer.runtime.AcoFlags;
import com.syaru.ae2craftingoptimizer.runtime.TickOrderProbe;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ReferenceLinkedOpenHashSet;

/**
 * Drives every CPU that has v3 work, once per server tick (END phase), and the automatic returns of
 * the {@link ReturnStore} (every {@link ReturnStore#RETRY_PERIOD} ticks). A CPU is registered when it
 * gets a job or loads saved state and dropped once it has nothing left, is taken apart or its core's
 * chunk unloads. Server
 * thread only.
 */
public final class UnifiedTicker {
    private static final ReferenceLinkedOpenHashSet<UnifiedHost> HOSTS = new ReferenceLinkedOpenHashSet<>();
    private static final ObjectArrayList<UnifiedHost> SCRATCH = new ObjectArrayList<>();
    private static int nextSlotId;

    private UnifiedTicker() {
    }

    static synchronized int nextSlotId() {
        return nextSlotId++;
    }

    public static void register(UnifiedHost host) {
        HOSTS.add(host);
    }

    /** {@code host} has no v3 work here any more (its core's chunk unloaded). */
    static void unregister(UnifiedHost host) {
        HOSTS.remove(host);
    }

    /** Whether {@code host} is driven by the ticker. */
    public static boolean isRegistered(UnifiedHost host) {
        return HOSTS.contains(host);
    }

    public static void tick(long serverTick) {
        if (AcoFlags.ENABLE_DIAG) {
            TickOrderProbe.unifiedTick();
        }
        SCRATCH.clear();
        SCRATCH.addAll(HOSTS);
        for (UnifiedHost host : SCRATCH) {
            if (!UnifiedJobs.tick(host, serverTick)) {
                HOSTS.remove(host);
            }
        }
        SCRATCH.clear();
        ReturnStores.active().retry(serverTick);
    }

    /** The registered CPUs on {@code grid} (those with v3 work). */
    static ObjectArrayList<UnifiedHost> on(IGrid grid) {
        ObjectArrayList<UnifiedHost> found = new ObjectArrayList<>();
        for (UnifiedHost host : HOSTS) {
            if (!host.aco$cpuGone() && host.aco$grid() == grid) {
                found.add(host);
            }
        }
        return found;
    }

    /** Forgets every CPU when the server stops. */
    public static void clear() {
        HOSTS.clear();
    }
}
