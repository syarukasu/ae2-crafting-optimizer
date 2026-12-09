package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingProvider;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.mask.WaitingBitMask;
import java.lang.reflect.Proxy;
import java.util.List;

/** Fixture access to the slow lane's seams: the inventory's primary-key index and a job's sink on a grid. */
public final class SlowLaneProbe {
    private SlowLaneProbe() {
    }

    /** How many primary keys the inventory's index holds keys for. */
    public static int heldPrimaryKeys(JobInventory inventory) {
        return inventory.heldPrimaryKeys();
    }

    /** {@code job}'s sink on {@code grid}, whose providers of any pattern are {@code providers}, ready for a tick. */
    public static JobSink sink(UnifiedJob job, IGrid grid, List<ICraftingProvider> providers, WaitingBitMask mask) {
        JobSink sink = new JobSink(job, new BigCountTable(), (g, details) -> providers);
        UnifiedHost host = (UnifiedHost) Proxy.newProxyInstance(SlowLaneProbe.class.getClassLoader(),
                new Class<?>[] {UnifiedHost.class}, (p, m, a) -> switch (m.getName()) {
                    case "aco$grid" -> grid;
                    case "aco$level", "aco$src" -> null;
                    default -> throw new AssertionError(m.getName());
                });
        sink.begin(host, mask, 1L);
        return sink;
    }
}
