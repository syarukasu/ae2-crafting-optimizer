package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.quantum.QuantumJobDriver;

/** Fixture access to the slow lane's input resolver over one table, and to a tick's cluster driver. */
public final class ResolverProbe {
    private final Resolution resolution = new Resolution();
    private final InputResolver resolver;

    public ResolverProbe(BigCountTable table) {
        this.resolver = new InputResolver(table, resolution);
    }

    /** The copies one choice of {@code details}' inputs covers, at most {@code max}; nothing is taken. */
    public long resolve(IPatternDetails details, long max) {
        return resolver.resolve(details, null, max);
    }

    /** The chosen copy as AE2's per-slot inputs. */
    public KeyCounter[] counters(int slots) {
        return resolution.counters(slots);
    }

    /** The container items of the chosen copy. */
    public KeyCounter containers() {
        return resolution.containers();
    }

    /** Takes {@code copies} copies of the choice out of the table. */
    public void take(long copies) {
        resolver.take(copies);
    }

    /** A tick's driver of {@code host}: it marks the CPU dirty only through {@link #dirty}. */
    public static QuantumJobDriver tickDriver(Object host) {
        return ClusterDriver.ticking((UnifiedHost) host);
    }

    /** Whether a tick's driver noted a change of the CPU's saved state. */
    public static boolean dirty(QuantumJobDriver driver) {
        return ((ClusterDriver) driver).dirty();
    }
}
