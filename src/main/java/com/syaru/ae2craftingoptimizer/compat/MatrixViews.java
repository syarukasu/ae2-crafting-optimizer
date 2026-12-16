package com.syaru.ae2craftingoptimizer.compat;

import appeng.api.crafting.IPatternDetails;
import appeng.crafting.pattern.AECraftingPattern;
import com.syaru.ae2craftingoptimizer.runtime.CraftingSlots;

/**
 * The parts of a pre-cache ExtendedAE assembler matrix (before 1.4.17) a batch push drives, each added to
 * its class by one marker mixin with no behaviour of its own. Every method is one step of the matrix's own
 * {@code pushPattern} path, see {@link MatrixBatch}.
 */
public final class MatrixViews {
    private MatrixViews() {
    }

    /** {@code thread} as a worker when its {@code acceptJob} would take a crafting pattern; null otherwise. */
    public static Worker free(Object thread) {
        return thread instanceof Worker worker && worker.aco$free() ? worker : null;
    }

    /** The pattern core: {@code TileAssemblerMatrixPattern}. */
    public interface Host {
        /** The gate of its {@code pushPattern}: matrix formed, grid node active, {@code details} listed. */
        boolean aco$accepts(IPatternDetails details);

        /** Its formed matrix's cluster, or null when the matrix is not formed or the cluster lacks its view. */
        Cluster aco$cluster();
    }

    /** The matrix: {@code ClusterAssemblerMatrix}. */
    public interface Cluster {
        /** {@code getAvailableCrafter}: the crafter core its {@code pushCraftingJob} would ask, or null. */
        Object aco$crafter();

        /** {@code updateCrafter}: refiles {@code crafter} by its used threads after it took a copy. */
        void aco$update(Object crafter);
    }

    /** A crafter core: {@code TileAssemblerMatrixCrafter}. */
    public interface Crafter {
        /** The first of its threads whose {@code acceptJob} would take a crafting pattern, or null. */
        Worker aco$freeThread();

        /** Its {@code saveChanges}: the chunk marked dirty and a save queued, once per tick. */
        void aco$changed();
    }

    /** A crafting thread: {@code CraftingThread}. */
    public interface Worker {
        /** The first test of its {@code acceptJob}: no pattern item held and an empty grid. */
        boolean aco$free();

        /**
         * The state its {@code acceptJob} leaves after the grid fill, the grid's change events included
         * ({@code reboot}), with no event fired: {@code grid} places the cells straight into its slots.
         */
        void aco$load(AECraftingPattern plan, CraftingSlots grid);

        /** {@code updateSleepiness}: awake, and its crafter told when that changed. */
        void aco$wake();
    }
}
