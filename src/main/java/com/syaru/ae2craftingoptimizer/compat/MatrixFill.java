package com.syaru.ae2craftingoptimizer.compat;

import appeng.crafting.pattern.AECraftingPattern;
import com.syaru.ae2craftingoptimizer.runtime.CraftingSlots;
import it.unimi.dsi.fastutil.objects.ReferenceArrayList;

/**
 * One batch into a pre-cache matrix whose gate passed, copy by copy as its {@code pushPattern} goes:
 * the cluster's available crafter ({@code getAvailableCrafter}), that crafter's first free thread
 * ({@code pushJob}, {@code acceptJob}), the thread's state after its grid fill, its sleepiness, the
 * crafter refiled ({@code updateCrafter}). It stops where that call would return false: no available
 * crafter, or none of its threads free. A crafter saves when it takes its first copy of the batch; the
 * saves its later copies would add in the same tick change nothing. The cluster may alternate between
 * crafters (its hash set reorders a refiled crafter), so the crafters saved are kept, by identity.
 */
final class MatrixFill {
    private final MatrixViews.Cluster cluster;
    private final AECraftingPattern pattern;
    private final CraftingSlots grid;
    private final MatrixFeed feed;
    private final ReferenceArrayList<Object> saved = new ReferenceArrayList<>();
    private Object last;

    MatrixFill(MatrixViews.Cluster cluster, AECraftingPattern pattern, CraftingSlots grid, MatrixFeed feed) {
        this.cluster = cluster;
        this.pattern = pattern;
        this.grid = grid;
        this.feed = feed;
    }

    /** Places up to {@code copies} copies; returns the copies taken. */
    long run(long copies) {
        long taken = 0L;
        while (taken < copies && one()) {
            taken++;
        }
        return taken;
    }

    private boolean one() {
        Object crafter = cluster.aco$crafter();
        MatrixViews.Worker thread = crafter instanceof MatrixViews.Crafter core ? core.aco$freeThread() : null;
        if (thread == null) {
            return false;
        }
        feed.handing();
        thread.aco$load(pattern, grid);
        if (crafter != last) {
            save((MatrixViews.Crafter) crafter);
        }
        thread.aco$wake();
        cluster.aco$update(crafter);
        feed.handed(true);
        return true;
    }

    /** The first copy of the batch into {@code crafter} (not the one before): its save, once. */
    private void save(MatrixViews.Crafter crafter) {
        last = crafter;
        if (!saved.contains(crafter)) {
            saved.add(crafter);
            crafter.aco$changed();
        }
    }
}
