package com.syaru.ae2craftingoptimizer.compat.extendedae;

import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.pattern.AECraftingPattern;
import com.syaru.ae2craftingoptimizer.compat.shape.ShapeChecks;
import com.syaru.ae2craftingoptimizer.runtime.audit.ForeignMixins;
import com.syaru.ae2craftingoptimizer.runtime.bulk.CraftingSlots;

/**
 * Batch pushes into an ExtendedAE assembler matrix ({@link MatrixBatchPort}). Each copy still takes one crafting thread
 * through the matrix's own choice of crafter and thread, so the copies a push places, and the threads, speed, power and
 * outputs that work them off, are those of one {@code pushPattern} per copy.
 * <ul>
 *   <li>Before ExtendedAE 1.4.17 ({@link #push}): the pattern core's gate runs once per batch; per copy the grid's
 *       cells go straight into the thread's slots ({@link Fill}), with none of the per-copy input counters, their
 *       removal and zero checks, and none of the nine change events (each a scan of the crafter's threads and a
 *       {@code Level.blockEntityChanged}), whose only effect, the thread's {@code reboot} flag, is set directly; each
 *       crafter saves once per batch, as nine saves in one tick leave it.</li>
 *   <li>From 1.4.17 ({@link #reuse}): the matrix's own {@code pushPattern} per copy. A thread that fills its grid from
 *       ExtendedAE's recipe cache never reads the inputs, so one set of input counters serves copy after copy until a
 *       thread consumes it (a cache miss), instead of new counters per copy. A pattern that allows substitutes never
 *       takes the cache: its threads fill from the inputs every time, which empties them, so each copy gets new
 *       counters, as per copy.</li>
 * </ul> Either takes only a copy that is, slot by slot, the pattern's own key times its cells and leaves no container
 * items ({@link MatrixBatchPort.Feed#exactGrid}). The pattern's substitution flags alone change nothing on that path:
 * the grid holds the same stacks and the matrix does the rest. A copy with substituted or other inputs, or with
 * container items, keeps the push per copy.
 */
public final class MatrixBatch {
    private static final String ROOT = "com.glodblock.github.extendedae.common.";
    private static final String[] PRE_CACHE = {MatrixViews.Inputs.PROVIDER,
        ROOT + "tileentities.matrix.TileAssemblerMatrixBase", ROOT + "me.matrix.ClusterAssemblerMatrix",
        ROOT + "tileentities.matrix.TileAssemblerMatrixCrafter", ROOT + "me.CraftingThread",
        ROOT + "me.CraftingMatrixThread", "appeng.util.inv.AppEngInternalInventory"};
    private static final String[] NATIVE = {MatrixViews.Inputs.PROVIDER, ROOT + "me.matrix.ClusterAssemblerMatrix",
        ROOT + "tileentities.matrix.TileAssemblerMatrixCrafter", ROOT + "me.CraftingThread",
        ROOT + "me.CraftingMatrixThread"};

    private MatrixBatch() {
    }

    /** Whether no foreign mixin changes a method a pre-cache matrix batch stands for. */
    public static boolean preCacheReady() {
        return Vetoes.PRE_CACHE_CLEAR;
    }

    /** Whether no foreign mixin changes a method a cached matrix batch counts on. */
    public static boolean nativeReady() {
        return Vetoes.NATIVE_CLEAR;
    }

    /** A batch into a pre-cache matrix; see {@link MatrixBatchPort#aco$pushCopies}. */
    public static long push(MatrixViews.Host host, AECraftingPattern pattern, long copies, MatrixBatchPort.Feed feed) {
        CraftingSlots grid = exactGrid(feed);
        if (grid == null) {
            return MatrixBatchPort.UNSUPPORTED;
        }
        if (!host.aco$accepts(pattern)) {
            return 0L;
        }
        MatrixViews.Cluster cluster = host.aco$cluster();
        return cluster == null ? MatrixBatchPort.UNSUPPORTED : new Fill(cluster, pattern, grid, feed).run(copies);
    }

    /** A batch into a cached matrix ({@code provider}); see {@link MatrixBatchPort#aco$pushCopies}. */
    public static long reuse(ICraftingProvider provider, AECraftingPattern pattern, long copies,
            MatrixBatchPort.Feed feed) {
        if (exactGrid(feed) == null) {
            return MatrixBatchPort.UNSUPPORTED;
        }
        KeyCounter[] rows = feed.rows();
        long taken = 0L;
        boolean took = true;
        while (took && taken < copies) {
            if (consumed(rows)) {
                rows = feed.rows();
            }
            feed.handing();
            took = provider.pushPattern(pattern, rows);
            feed.handed(took);
            taken += took ? 1L : 0L;
        }
        return taken;
    }

    /** The copy's grid when it is exactly the pattern's own keys and leaves no container items; else null. */
    private static CraftingSlots exactGrid(MatrixBatchPort.Feed feed) {
        return feed.leavesContainers() ? null : feed.exactGrid();
    }

    /** A thread filled its grid from the inputs: AE2's fill empties every row or throws. */
    private static boolean consumed(KeyCounter[] rows) {
        for (KeyCounter row : rows) {
            if (row.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /** Read once, after the mixins of every mod were applied. */
    private static final class Vetoes {
        static final boolean PRE_CACHE_CLEAR = clear("MatrixBatchMixin", PRE_CACHE);
        static final boolean NATIVE_CLEAR = clear("MatrixNativeBatchMixin", NATIVE);

        private Vetoes() {
        }

        private static boolean clear(String mixin, String[] classes) {
            boolean clear = true;
            for (String name : classes) {
                clear &= !ForeignMixins.methodsVetoed(name, ShapeChecks.methods(mixin, name));
            }
            return clear;
        }
    }

    /**
     * One batch into a pre-cache matrix whose gate passed, copy by copy as its {@code pushPattern} goes: the
     * cluster's available crafter ({@code getAvailableCrafter}), that crafter's first free thread ({@code pushJob},
     * {@code acceptJob}), the thread's state after its grid fill, its sleepiness, the crafter refiled
     * ({@code updateCrafter}). It stops where that call would return false: no available crafter, or none of its
     * threads free.
     * <p>A visit takes copies into one crafter while the cluster still offers it after each refile (its hash set
     * may reorder a refiled crafter, so it is asked after every copy). The visit counts the crafter's used threads
     * once ({@code usedThread}) and then one more per thread it fills, as that method would (a free thread with a plan
     * left is counted anew), so each refile gets the count the cluster's own {@code updateCrafter} would read three times, and does the same cache and set
     * operations. A crafter's threads before the last one it filled stay taken, so the next free one is searched
     * after it. A crafter saves on the first copy of a visit; the saves its later copies would add in the same tick
     * change nothing.
     */
    private static final class Fill {
        private final MatrixViews.Cluster cluster;
        private final AECraftingPattern pattern;
        private final CraftingSlots grid;
        private final MatrixBatchPort.Feed feed;
        private Object next;
        private boolean stalled;

        Fill(MatrixViews.Cluster cluster, AECraftingPattern pattern, CraftingSlots grid, MatrixBatchPort.Feed feed) {
            this.cluster = cluster;
            this.pattern = pattern;
            this.grid = grid;
            this.feed = feed;
        }

        /** Places up to {@code copies} copies; returns the copies taken. */
        long run(long copies) {
            long taken = 0L;
            next = cluster.aco$crafter();
            while (taken < copies && !stalled && next instanceof MatrixViews.Crafter core) {
                taken += visit(core, copies - taken);
            }
            return taken;
        }

        /**
         * Copies into {@code core}, at most {@code wanted}, while it stays the cluster's available crafter; stalls the
         * batch when it is offered with no free thread, where its {@code pushJob} returns false.
         */
        private long visit(MatrixViews.Crafter core, long wanted) {
            int used = core.aco$used();
            long taken = 0L;
            int slot = core.aco$freeFrom(0);
            while (slot >= 0) {
                used = place(core, core.aco$thread(slot), used, taken == 0L);
                taken++;
                if (taken == wanted) {
                    return taken;
                }
                next = cluster.aco$crafter();
                if (next != core) {
                    return taken;
                }
                slot = core.aco$freeFrom(slot + 1);
            }
            stalled = true;
            return taken;
        }

        /** One copy into {@code thread} of {@code core}, then its refile; returns the crafter's used threads after. */
        private int place(MatrixViews.Crafter core, MatrixViews.Worker thread, int used, boolean first) {
            boolean planned = thread.aco$planned();
            feed.handing();
            thread.aco$load(pattern, grid);
            if (first) {
                core.aco$changed();
            }
            thread.aco$wake();
            int now = planned ? core.aco$used() : used + 1;
            if (!cluster.aco$filed(core, now)) {
                cluster.aco$refile(core, now, now < MatrixViews.THREADS);
            }
            feed.handed(true);
            return now;
        }
    }
}
