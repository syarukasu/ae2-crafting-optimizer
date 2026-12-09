package com.syaru.ae2craftingoptimizer.v3.exec;

import it.unimi.dsi.fastutil.ints.IntArrayList;

/**
 * The task indices one job's tick still passes over ({@link TaskStep}). The first pass visits every
 * task; each later pass visits only the tasks that pushed in the pass before. A task that pushes nothing
 * leaves the list at once: when full (every provider busy or refused it, no provider, no energy) for
 * the rest of the tick, as nothing in the tick can open it again; when waiting for materials it is
 * parked, and the parked tasks come back for an O(1) look only after the job's inventory or the
 * network storage moved since the first of them was parked, so an input that arrives within the tick is
 * still pushed in it, as AE2's own loop would.
 */
final class ActiveTasks {
    private IntArrayList current = new IntArrayList();
    private IntArrayList next;
    private final IntArrayList parked = new IntArrayList();
    /** Inventory and network versions when the first of the parked tasks was parked. */
    private final long[] parkedAt = new long[2];
    private int cursor;
    private long visits;

    ActiveTasks(final int taskCount) {
        this.next = new IntArrayList(taskCount);
        for (int index = 0; index < taskCount; index++) {
            this.next.add(index);
        }
    }

    /** Starts a pass over the tasks that pushed in the pass before (all of them on the first pass). */
    void beginPass(final long inventoryVersion, final long networkVersion) {
        final IntArrayList visited = this.current;
        this.current = this.next;
        this.next = visited;
        this.next.clear();
        this.cursor = 0;
        if (!this.parked.isEmpty()
                && (this.parkedAt[0] != inventoryVersion || this.parkedAt[1] != networkVersion)) {
            this.current.addAll(this.parked);
            this.parked.clear();
        }
    }

    /** The next task index of this pass, or -1 when the pass has visited them all. */
    int nextTask() {
        if (this.cursor >= this.current.size()) {
            return -1;
        }
        this.visits++;
        return this.current.getInt(this.cursor++);
    }

    /** The task pushed in this pass: it is visited again in the next. */
    void progressed(final int index) {
        this.next.add(index);
    }

    /** The task waits for materials: out of the passes until what it waits on may have moved. */
    void park(final int index, final long inventoryVersion, final long networkVersion) {
        if (this.parked.isEmpty()) {
            this.parkedAt[0] = inventoryVersion;
            this.parkedAt[1] = networkVersion;
        }
        this.parked.add(index);
    }

    /** How many task visits the tick made so far, over all its passes. */
    long visits() {
        return this.visits;
    }
}
