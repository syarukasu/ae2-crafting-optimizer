package com.syaru.ae2craftingoptimizer.unified.exec;

import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import com.syaru.ae2craftingoptimizer.api.ClusterOwner;
import net.minecraft.world.level.Level;

/** Where a v3 job runs, as its pushes and draws see it: the grid, level and action source of its CPU. */
public interface JobPlace {
    IGrid aco$grid();

    Level aco$level();

    IActionSource aco$src();

    /** The v3 CPU that is {@code cpu}, an AE2 CPU, a quantum computer or one of its sub-CPUs, or null. */
    static JobPlace of(Object cpu) {
        if (cpu instanceof JobPlace place) {
            return place;
        }
        return cpu instanceof ClusterOwner owner && owner.aco$cluster() instanceof JobPlace place ? place : null;
    }
}
