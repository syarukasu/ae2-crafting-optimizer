package com.syaru.ae2craftingoptimizer.unified.exec;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingProvider;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedHost;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.mask.WaitingBitMask;
import java.lang.reflect.Proxy;
import java.util.List;

/** Fixture access to the slow lane's seams: the inventory's primary-key index and a job's sink on a grid. */
public final class SlowLaneProbe {
    private SlowLaneProbe() {
    }

    /** AE2's power of one copy of {@code details}, whose every slot takes its first choice ({@link JobEnergy}). */
    public static double exactPower(IPatternDetails details) {
        return JobEnergy.exactPower(details);
    }

    /** How many primary keys the inventory's index holds keys for. */
    public static int heldPrimaryKeys(JobInventory inventory) {
        return inventory.heldPrimaryKeys();
    }

    /** {@code job}'s sink on {@code grid}, whose providers of any pattern are {@code providers}, ready for a tick. */
    public static JobSink sink(UnifiedJob job, IGrid grid, List<ICraftingProvider> providers, WaitingBitMask mask) {
        return sink(job, grid, (g, details) -> providers, mask);
    }

    /** {@code job}'s sink on {@code grid} with {@code providers}, ready for server tick 1. */
    public static JobSink sink(UnifiedJob job, IGrid grid, JobSink.Providers providers, WaitingBitMask mask) {
        JobSink sink = new JobSink(job, new BigCountTable(), providers);
        begin(sink, grid, mask, 1L);
        return sink;
    }

    /** Prepares {@code sink} for server tick {@code tick} on {@code grid}. */
    public static void begin(JobSink sink, IGrid grid, WaitingBitMask mask, long tick) {
        sink.begin(host(grid), mask, tick);
    }

    private static UnifiedHost host(IGrid grid) {
        return (UnifiedHost) Proxy.newProxyInstance(SlowLaneProbe.class.getClassLoader(),
                new Class<?>[] {UnifiedHost.class}, (p, m, a) -> switch (m.getName()) {
                    case "aco$grid" -> grid;
                    case "aco$level", "aco$src" -> null;
                    default -> throw new AssertionError(m.getName());
                });
    }
}
