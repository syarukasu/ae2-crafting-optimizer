package com.syaru.ae2craftingoptimizer.unified.front;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEKey;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import it.unimi.dsi.fastutil.objects.ReferenceLinkedOpenHashSet;
import java.util.Set;

/**
 * What the ACO orders of the Advanced AE quantum computers on a grid await, reported to AE2's crafting service where
 * Advanced AE reports its sub-CPUs' jobs (its own {@code CraftingService} mixin), so that level emitters in crafting
 * mode see an order there as they see a sub-CPU's job: an order runs on the quantum computer itself, on no sub-CPU
 * logic the service reads. In the service's tick, before it recounts what is being crafted:
 * <ol>
 *   <li>the grid's quantum computers whose v3 jobs did not run yet in this tick run now ({@link #tick}), where Advanced
 *       AE ticks its sub-CPUs' jobs (a quantum computer with a sub-CPU job ran in that sub-CPU's tick already);</li>
 *   <li>a change of what any of them awaits since the service last read it makes the service recount ({@link
 *       #tick}), as a sub-CPU logic modified in this tick does;</li>
 *   <li>the recount adds the keys their orders await ({@link #addAll}), and the service's count of a key adds what they
 *       await of it ({@link #requested}), as Advanced AE adds its sub-CPUs'. A standard craft on a sub-CPU is reported
 *       by its logic, which fronts it, and is not added again here.</li>
 * </ol>
 * A quantum computer whose orders all ended is read once more, so the service hears that they await nothing. Server
 * thread only.
 */
public final class QuantumWaits {
    /** The quantum computers whose orders awaited anything when the service last read them. */
    private static final ReferenceLinkedOpenHashSet<UnifiedHost> SHOWN = new ReferenceLinkedOpenHashSet<>();

    private QuantumWaits() {
    }

    /**
     * Runs the grid's quantum computers whose v3 jobs did not run yet in {@code serverTick}; whether what their orders
     * await changed since the service last read it.
     */
    public static boolean tick(IGrid grid, long serverTick) {
        UnifiedTicker.catchUp(grid, serverTick, true);
        boolean shown = reread(grid);
        boolean added = read(grid);
        return shown || added;
    }

    /** Adds every key the ACO orders of the grid's quantum computers await (the service's recount). */
    public static void addAll(IGrid grid, Set<AEKey> out) {
        for (UnifiedHost host : UnifiedTicker.clusters()) {
            if (onCluster(host, grid)) {
                OrderWaits.addOrders(host, out);
            }
        }
    }

    /** What the ACO orders of the grid's quantum computers await of {@code key}, up to a long. */
    public static long requested(IGrid grid, AEKey key) {
        long sum = 0L;
        for (UnifiedHost host : UnifiedTicker.clusters()) {
            sum = plus(sum, onCluster(host, grid) ? OrderWaits.orders(host, key) : 0L);
        }
        return sum;
    }

    /**
     * {@code base + orders}, held at {@link Long#MAX_VALUE} where the sum does not fit a long (the service's count of a
     * key, AE2's own and Advanced AE's, plus what the orders await of it). {@code orders} is never negative.
     */
    public static long plus(long base, long orders) {
        return base > Long.MAX_VALUE - orders ? Long.MAX_VALUE : base + orders;
    }

    /** Forgets every quantum computer when the server stops. */
    static void clear() {
        SHOWN.clear();
    }

    /**
     * The quantum computers on {@code grid} the service last heard awaiting something, read again: one that awaits
     * nothing now (its orders ended) is read a last time, one taken apart or off any grid is forgotten (the service
     * recounts when its CPUs change).
     */
    private static boolean reread(IGrid grid) {
        boolean changed = false;
        ObjectIterator<UnifiedHost> shown = SHOWN.iterator();
        while (shown.hasNext()) {
            UnifiedHost host = shown.next();
            if (host.aco$grid() == grid) {
                long stamp = OrderWaits.stamp(host);
                changed |= host.aco$waitsChanged(stamp);
                forgetIf(shown, stamp == 0L);
            } else {
                forgetIf(shown, host.aco$grid() == null || host.aco$cpuGone());
            }
        }
        return changed;
    }

    /** The quantum computers on {@code grid} with v3 work the service has not heard of yet, read. */
    private static boolean read(IGrid grid) {
        boolean changed = false;
        for (UnifiedHost host : UnifiedTicker.clusters()) {
            if (onCluster(host, grid) && SHOWN.add(host)) {
                changed |= host.aco$waitsChanged(OrderWaits.stamp(host));
            }
        }
        return changed;
    }

    private static void forgetIf(ObjectIterator<UnifiedHost> shown, boolean forget) {
        if (forget) {
            shown.remove();
        }
    }

    private static boolean onCluster(UnifiedHost host, IGrid grid) {
        return host.aco$ordersOnCluster() && !host.aco$cpuGone() && host.aco$grid() == grid;
    }
}
