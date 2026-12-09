package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import net.minecraft.world.level.Level;

/**
 * A crafting CPU that can run one v3 job: an AE2 crafting CPU, or an Advanced AE (and AQE) quantum
 * computer as a whole. Implemented by the cluster mixins.
 */
public interface UnifiedHost {
    UnifiedSlot aco$slot();

    /** Whether the CPU was taken apart (re-formed); its job lives on in the saved state of the re-formed CPU. */
    boolean aco$cpuGone();

    /** Whether the CPU is formed, powered and on a grid. */
    boolean aco$cpuActive();

    /** Whether AE2 or Advanced AE runs a job of its own on this CPU. */
    boolean aco$ownJobs();

    IGrid aco$grid();

    Level aco$level();

    IActionSource aco$src();

    int aco$coProcessors();

    /** Free crafting storage as the CPU reports it. */
    long aco$freeBytes();

    void aco$markDirty();

    /** How the CPU's saved job writes and reads keys and patterns: AE2's own codecs. */
    default JobCodecs aco$codecs() {
        return JobCodecs.AE2;
    }
}
