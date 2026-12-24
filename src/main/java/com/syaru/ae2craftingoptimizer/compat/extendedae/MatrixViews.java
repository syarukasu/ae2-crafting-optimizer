package com.syaru.ae2craftingoptimizer.compat.extendedae;

import appeng.api.crafting.IPatternDetails;
import appeng.crafting.pattern.AECraftingPattern;
import com.syaru.ae2craftingoptimizer.compat.shape.MatrixShapes;
import com.syaru.ae2craftingoptimizer.runtime.bulk.CraftingSlots;

/**
 * The parts of a pre-cache ExtendedAE assembler matrix (before 1.4.17) a batch push drives, each added to
 * its class by one marker mixin with no behaviour of its own. Every method is one step of the matrix's own
 * {@code pushPattern} path, see {@link MatrixBatch}.
 */
public final class MatrixViews {
    /** A crafter core's threads, as {@link MatrixShapes} checked them. */
    public static final int THREADS = MatrixShapes.CRAFTER_THREADS;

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

        /**
         * The first test of {@code updateCrafter}: the status cache already holds {@code used} for {@code crafter},
         * and that call returns without refiling it.
         */
        boolean aco$filed(Object crafter, int used);

        /**
         * The rest of {@code updateCrafter} with {@code used} for each of its {@code usedThread} calls: the
         * status cache set, {@code crafter} removed from the available and busy sets and added back by
         * {@code addCrafter}, to the available set when {@code free} ({@code used} below {@link MatrixViews#THREADS}).
         */
        void aco$refile(Object crafter, int used, boolean free);
    }

    /** A crafter core: {@code TileAssemblerMatrixCrafter}. */
    public interface Crafter {
        /** {@code usedThread}: its threads holding any grid stack, or a plan (not in ExtendedAE 1.4.2). */
        int aco$used();

        /**
         * The index of the first of its threads, at {@code from} or after, whose {@code acceptJob} would take a
         * crafting pattern ({@link #free}); -1 when none does.
         */
        int aco$freeFrom(int from);

        /** Its thread at {@code index}. */
        Worker aco$thread(int index);

        /** Its {@code saveChanges}: the chunk marked dirty and a save queued, once per tick. */
        void aco$changed();
    }

    /** A crafting thread: {@code CraftingThread}. */
    public interface Worker {
        /** The first test of its {@code acceptJob}: no pattern item held and an empty grid. */
        boolean aco$free();

        /**
         * Whether it still has a current pattern ({@code getCurrentPattern}). A free thread has none but after a load
         * that went wrong; {@code usedThread} then counts it or not, by the ExtendedAE build.
         */
        boolean aco$planned();

        /**
         * The state its {@code acceptJob} leaves after the grid fill, the grid's change events included
         * ({@code reboot}), with no event fired: {@code grid} places the cells straight into its slots.
         */
        void aco$load(AECraftingPattern plan, CraftingSlots grid);

        /** {@code updateSleepiness}: awake, and its crafter told when that changed. */
        void aco$wake();
    }

    /** The pre-cache ExtendedAE matrix consumes AE2 crafting rows synchronously and never stores them. */
    public interface Inputs {
        String PROVIDER = "com.glodblock.github.extendedae.common.tileentities.matrix.TileAssemblerMatrixPattern";

        static boolean reusable(Object provider) {
            return provider instanceof Inputs && PROVIDER.equals(provider.getClass().getName());
        }
    }
}
