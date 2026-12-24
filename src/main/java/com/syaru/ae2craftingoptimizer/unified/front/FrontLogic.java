package com.syaru.ae2craftingoptimizer.unified.front;

import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.inv.ListCraftingInventory;
import com.syaru.ae2craftingoptimizer.api.JobAccess;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.nbt.CompoundTag;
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

    /** Whether the logic runs a job of its own (an AE2 job left to the logic), not one that only shows its v3 job. */
    default boolean aco$ownJob() {
        return this instanceof Shown shown && shown.aco$held() != null && !shown.aco$shows();
    }

    /** The job the logic runs itself with what it holds for it, or null ({@code OwnJobs}). */
    OwnJob aco$ownJobParts();

    /**
     * The logic lets go of its own job without ending it: the job, its items and its link moved to the
     * v3 engine ({@code OwnJobs}). The link stays open, the owner is not told, nothing is stored back.
     */
    void aco$dropOwnJob();

    /** The CPU whose jobs the v3 engine runs (the AE2 CPU, or the sub-CPU's quantum computer). */
    UnifiedHost aco$host();

    /** The CPU AE2 and its menus see: the AE2 CPU, or the Advanced AE sub-CPU. */
    ICraftingCPU aco$cpu();

    boolean aco$cpuActive();

    /** The storage the CPU offers a new job, as AE2's {@code trySubmitJob} checks it. */
    default long aco$freeBytes() {
        return aco$cpu().getAvailableStorage();
    }

    Level aco$level();

    /** AE2's {@code updateOutput}: the stack the CPU shows, null for none. */
    void aco$updateOutput(GenericStack stack);

    /** Whether a menu listens to the logic's changes. */
    boolean aco$watched();

    /** Tells the logic's listeners (open menus) that {@code key} changed. */
    void aco$changed(AEKey key);

    /** The logic changed for AE2's status list and its CPU must be saved. */
    void aco$touch();

    /**
     * A job an AE2 or Advanced AE CPU logic runs itself (one read from a save made before the v3 engine ran
     * its crafts), with what the logic holds for it: the CPU's inventory and the elapsed-time tracker in its
     * saved form.
     *
     * @param job the executing job
     * @param inventory the logic's inventory (the job's items)
     * @param tracker the job's elapsed-time tracker, as AE2 saves it
     */
    record OwnJob(JobAccess job, ListCraftingInventory inventory, CompoundTag tracker) {
        /** Jobs that stay on their logic; weak, so a finished job is forgotten with it. */
        private static final Set<Object> KEPT = Collections.newSetFromMap(new WeakHashMap<>());

        /** The own job of {@code logic}, if it holds one, stays on it. */
        public static void keep(FrontLogic logic) {
            if (logic.aco$ownJob()) {
                keep(logic.aco$ownJobParts().job());
            }
        }

        public static void keep(JobAccess job) {
            KEPT.add(job);
        }

        public static boolean kept(JobAccess job) {
            return KEPT.contains(job);
        }
    }

    /**
     * A CPU logic that keeps the AE2 job its {@code trySubmitJob} made while the v3 engine runs that craft ({@link
     * ShownJob}), so that other mods' code finds the job where AE2 keeps it. Implemented beside {@link FrontLogic} by the
     * CPU logic mixins. Server thread only.
     */
    interface Shown {
        /** Whether the AE2 job the logic holds only shows the v3 job it fronts, and is not run by the logic. */
        boolean aco$shows();

        void aco$shows(boolean shown);

        /** The logic's inventory: empty while it shows a job, but for what other mods put into it. */
        ListCraftingInventory aco$inventory();

        /**
         * What other mods' hooks on the logic say it awaits beside its v3 job: AE2's own answers of the emptied shown job,
         * their additions included.
         */
        default KeyCounter aco$aside() {
            return ShownJob.answers(this);
        }

        /** The logic's own {@code getAllWaitingFor}, other mods' hooks included. */
        void getAllWaitingFor(Set<AEKey> out);

        /** The logic's own {@code getWaitingFor}, other mods' hooks included. */
        long getWaitingFor(AEKey key);

        /** The AE2 job the logic holds, shown or its own, or null. */
        JobAccess aco$held();

        /** AE2's own {@code finishJob} of the job the logic holds, other mods' hooks included. */
        void aco$finishHeld(boolean success);
    }

    /**
     * A CPU logic whose craft the player can pause from the CPU's screen (AE2-UELM). While a craft runs as a v3 job, the
     * logic keeps for it what AE2-UELM keeps in its own job. Server thread only.
     */
    interface Pausable {
        /** Whether the player paused the craft the logic fronts. */
        boolean aco$paused();

        /** Whether the player paused the job the logic runs itself. */
        boolean aco$ownPaused();

        /** The craft the logic fronts from now on is paused, or not. */
        void aco$pause(boolean paused);

        /** Whether the player paused the job {@code logic} runs itself; never where AE2 has no such button. */
        static boolean ownPaused(FrontLogic logic) {
            return logic instanceof Pausable pausable && pausable.aco$ownPaused();
        }

        /** {@code logic} fronts another craft from now on, paused or not. */
        static void began(FrontLogic logic, boolean paused) {
            if (logic instanceof Pausable pausable) {
                pausable.aco$pause(paused);
            }
        }
    }
}
