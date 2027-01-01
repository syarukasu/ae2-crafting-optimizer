package com.syaru.ae2craftingoptimizer.unified.front;

import appeng.api.networking.IGrid;
import com.syaru.ae2craftingoptimizer.unified.exec.RuntimeHost;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ReferenceLinkedOpenHashSet;

/**
 * Knows every CPU that has v3 work and runs each once per server tick, inside AE2's own crafting tick:
 * <ol>
 *   <li>a CPU's logic {@code tickCraftingLogic} (HEAD) runs its CPU's jobs ({@link #tickHost}), in AE2's
 *       own CPU order and at the place AE2 would run the CPU's own job;</li>
 *   <li>a quantum computer with no sub-CPU job runs where Advanced AE ticks its sub-CPUs in the crafting
 *       service's tick, before the service recounts what is being crafted ({@link QuantumWaits#tick});</li>
 *   <li>at the end of the crafting service's tick ({@code onServerEndTick} TAIL) the CPUs of that grid
 *       whose logic was not ticked (a CPU no logic reached) catch up ({@link #catchUp});</li>
 *   <li>{@link ClusterJobs#tryClaimTick} lets each CPU run at most once per tick, whichever comes first.</li>
 * </ol>
 * A CPU on no grid of ACO's, or taken apart, is only parked or dropped ({@link #sweep}); it runs nothing.
 * A CPU is registered when it gets a job or loads saved state and dropped once it has nothing left, is taken
 * apart or its core's chunk unloads. Server thread only.
 */
public final class UnifiedTicker {
    private static final ReferenceLinkedOpenHashSet<UnifiedHost> HOSTS = new ReferenceLinkedOpenHashSet<>();
    /** Of {@link #HOSTS}, the quantum computers ({@link UnifiedHost#aco$ordersOnCluster}). */
    private static final ReferenceLinkedOpenHashSet<UnifiedHost> CLUSTERS = new ReferenceLinkedOpenHashSet<>();
    private static final ObjectArrayList<UnifiedHost> SCRATCH = new ObjectArrayList<>();
    private static boolean scanning;
    private static int nextSlotId;
    /**
     * Of {@link #HOSTS}, those no logic ran in the last tick and those that came since: the only ones a crafting service looks
     * for at the end of its tick. Any other is ticked by its logic, as in the tick before; should that stop, it is looked for
     * from the next tick on.
     */
    private static final ReferenceLinkedOpenHashSet<UnifiedHost> LATE = new ReferenceLinkedOpenHashSet<>();
    /** The last tick a crafting service ended. */
    private static long ended = Long.MIN_VALUE;

    private UnifiedTicker() {
    }

    static synchronized int nextSlotId() {
        return nextSlotId++;
    }

    public static void register(UnifiedHost host) {
        if (HOSTS.add(host)) {
            LATE.add(host);
            if (host.aco$ordersOnCluster()) {
                CLUSTERS.add(host);
            }
        }
    }

    private static void forget(UnifiedHost host) {
        if (HOSTS.remove(host)) {
            LATE.remove(host);
            CLUSTERS.remove(host);
        }
    }

    /** {@code host} has no v3 work here any more (its core's chunk unloaded). */
    static void unregister(UnifiedHost host) {
        forget(host);
    }

    /** Whether {@code host} is driven by the ticker. */
    public static boolean isRegistered(UnifiedHost host) {
        return HOSTS.contains(host);
    }

    /**
     * Runs {@code host}'s jobs for server tick {@code serverTick}, unless they already ran in it. A CPU
     * with no v3 work costs one set lookup.
     */
    public static void tickHost(UnifiedHost host, long serverTick) {
        if (host == null || !HOSTS.contains(host) || !host.aco$jobs().tryClaimTick(serverTick)) {
            return;
        }
        if (!UnifiedJobs.tick(host, serverTick)) {
            forget(host);
        }
    }

    /**
     * The crafting service of {@code grid} ended its tick: the CPUs on it whose jobs did not run yet in
     * {@code serverTick} run now.
     */
    public static void catchUp(IGrid grid, long serverTick) {
        ended = serverTick;
        catchUp(grid, serverTick, false);
    }

    /**
     * {@link #catchUp(IGrid, long)}, of only the quantum computers ({@link UnifiedHost#aco$ordersOnCluster}) when
     * {@code clustersOnly}: where Advanced AE ticks its sub-CPUs in the service's tick ({@link QuantumWaits#tick}).
     */
    static void catchUp(IGrid grid, long serverTick, boolean clustersOnly) {
        ReferenceLinkedOpenHashSet<UnifiedHost> hosts = clustersOnly ? CLUSTERS : LATE;
        if (hosts.isEmpty() || grid == null) {
            return;
        }
        ObjectArrayList<UnifiedHost> due = borrow();
        try {
            for (UnifiedHost host : hosts) {
                if (behind(host, grid, serverTick, clustersOnly)) {
                    due.add(host);
                }
            }
            for (int i = 0; i < due.size(); i++) {
                tickHost(due.get(i), serverTick);
            }
        } finally {
            giveBack(due);
        }
    }

    private static boolean behind(UnifiedHost host, IGrid grid, long serverTick, boolean clustersOnly) {
        return !host.aco$jobs().tickedIn(serverTick) && host.aco$grid() == grid
                && (!clustersOnly || host.aco$ordersOnCluster());
    }

    /** The quantum computers with v3 work, in registration order (live: read it, never change it, while iterating). */
    static Iterable<UnifiedHost> clusters() {
        return CLUSTERS;
    }

    /**
     * The end of the server tick: a CPU taken apart is dropped, and one on no grid of ACO's (its cable cut,
     * its grid gone) is parked, without claiming the tick, so it runs nothing and runs again on its first
     * crafting tick on a grid.
     */
    public static void sweep() {
        LATE.clear();
        if (HOSTS.isEmpty()) {
            return;
        }
        ObjectArrayList<UnifiedHost> due = borrow();
        try {
            for (UnifiedHost host : HOSTS) {
                if (host.aco$cpuGone() || RuntimeHost.of(host.aco$grid()) == null) {
                    due.add(host);
                }
                if (ended == Long.MIN_VALUE || !host.aco$jobs().tickedIn(ended)) {
                    LATE.add(host);
                }
            }
            settle(due);
        } finally {
            giveBack(due);
        }
    }

    /** Parks or drops each CPU of {@code due}; one left with nothing is forgotten. */
    private static void settle(ObjectArrayList<UnifiedHost> due) {
        for (int i = 0; i < due.size(); i++) {
            UnifiedHost host = due.get(i);
            if (!UnifiedJobs.tick(host, Long.MIN_VALUE)) {
                forget(host);
            }
        }
    }

    /** The shared scratch list, or a new one for a nested scan (never in AE2's own tick order). */
    private static ObjectArrayList<UnifiedHost> borrow() {
        if (scanning) {
            return new ObjectArrayList<>();
        }
        scanning = true;
        return SCRATCH;
    }

    private static void giveBack(ObjectArrayList<UnifiedHost> list) {
        list.clear();
        if (list == SCRATCH) {
            scanning = false;
        }
    }

    /** Every registered CPU, in registration order (a copy, for tools and fixtures). */
    static UnifiedHost[] registered() {
        return HOSTS.toArray(new UnifiedHost[0]);
    }

    /** The registered CPUs on {@code grid} (those with v3 work). */
    public static ObjectArrayList<UnifiedHost> on(IGrid grid) {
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
        CLUSTERS.clear();
        LATE.clear();
        ended = Long.MIN_VALUE;
        QuantumWaits.clear();
        SCRATCH.clear();
        scanning = false;
    }
}
