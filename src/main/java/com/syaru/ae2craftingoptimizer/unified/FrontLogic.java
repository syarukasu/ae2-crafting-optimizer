package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import net.minecraft.world.level.Level;

/**
 * A CPU logic (AE2's {@code CraftingCpuLogic}, Advanced AE's {@code AdvCraftingCPULogic}) whose standard
 * craft runs as a v3 job: the logic keeps no AE2 job and stays the job's face for AE2 and other mods,
 * its link, menus, status and saved state answered from the {@link StandardFront}. Server thread only.
 */
public interface FrontLogic {
    /** The v3 job this logic fronts, or null. */
    StandardFront aco$front();

    void aco$front(StandardFront front);

    /** Whether the logic runs a job of its own (an AE2 job left to the logic). */
    boolean aco$ownJob();

    /** The job the logic runs itself with what it holds for it, or null ({@link OwnJobs}). */
    OwnJob aco$ownJobParts();

    /**
     * The logic lets go of its own job without ending it: the job, its items and its link moved to the
     * v3 engine ({@link OwnJobs}). The link stays open, the owner is not told, nothing is stored back.
     */
    void aco$dropOwnJob();

    /** The CPU whose jobs the v3 engine runs (the AE2 CPU, or the sub-CPU's quantum computer). */
    UnifiedHost aco$host();

    /** The CPU AE2 and its menus see: the AE2 CPU, or the Advanced AE sub-CPU. */
    ICraftingCPU aco$cpu();

    boolean aco$cpuActive();

    /** The storage the CPU offers a new job, as AE2's {@code trySubmitJob} checks it. */
    long aco$freeBytes();

    Level aco$level();

    /** AE2's {@code updateOutput}: the stack the CPU shows, null for none. */
    void aco$updateOutput(GenericStack stack);

    /** Whether a menu listens to the logic's changes. */
    boolean aco$watched();

    /** Tells the logic's listeners (open menus) that {@code key} changed. */
    void aco$changed(AEKey key);

    /** The logic changed for AE2's status list and its CPU must be saved. */
    void aco$touch();
}
