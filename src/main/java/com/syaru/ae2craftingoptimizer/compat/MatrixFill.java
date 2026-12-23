package com.syaru.ae2craftingoptimizer.compat;

import appeng.crafting.pattern.AECraftingPattern;
import com.syaru.ae2craftingoptimizer.runtime.CraftingSlots;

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
final class MatrixFill {
    private final MatrixViews.Cluster cluster;
    private final AECraftingPattern pattern;
    private final CraftingSlots grid;
    private final MatrixFeed feed;
    private Object next;
    private boolean stalled;

    MatrixFill(MatrixViews.Cluster cluster, AECraftingPattern pattern, CraftingSlots grid, MatrixFeed feed) {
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
