package com.syaru.ae2craftingoptimizer.v3.exec;

import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import it.unimi.dsi.fastutil.ints.IntArrayList;

/**
 * The task indices one job's tick still passes over ({@link TaskStep}). The first pass visits every
 * task; each later pass visits only the tasks that pushed in the pass before and the waiting tasks a
 * supply in it may have opened ({@link ParkedTasks}), never the whole list again. A task that pushes
 * nothing leaves the list at once: when full (every provider busy or refused it, no provider, no energy)
 * for the rest of the tick, as nothing in the tick can open it again; when waiting for materials it is
 * parked until what it waits on arrives, so an input that arrives within the tick is still pushed in it,
 * as AE2's own loop would.
 */
final class ActiveTasks {
    private IntArrayList current = new IntArrayList();
    private IntArrayList next = new IntArrayList();
    private final ParkedTasks parked = new ParkedTasks(current);
    private int cursor;
    private int repeats;
    private final SweepCount sweeps = new SweepCount();

    void start(final int taskCount, AssemblyTurns turns) {
        this.sweeps.start(taskCount);
        this.parked.start(taskCount);
        this.current.clear();
        this.next.clear();
        this.next.ensureCapacity(taskCount);
        for (int index = 0; index < taskCount; index++) {
            this.next.add(index);
        }
        if (turns != null) {
            turns.arrange(this.next);
        }
    }

    /** Starts a pass over the tasks that pushed in the pass before and the parked tasks a supply woke. */
    void beginPass(final BigCountTable inventory, final BatchSink sink) {
        final IntArrayList visited = this.current;
        this.current = this.next;
        this.next = visited;
        this.next.clear();
        this.cursor = 0;
        // Continuing tasks precede any newly supplied tasks appended by wake.
        this.repeats = this.sweeps.visits() == 0L ? 0 : this.current.size();
        this.parked.wake(inventory, sink, this.current);
    }

    /** The next task index of this pass, or -1 when the pass has visited them all. */
    int nextTask() {
        if (this.cursor >= this.current.size()) {
            return -1;
        }
        this.sweeps.visited();
        return this.current.getInt(this.cursor++);
    }

    /** True on the initial visit or on resuming after a same-tick material arrival. */
    boolean firstTurn() {
        return this.cursor > this.repeats;
    }

    /** The task pushed in this pass: it is visited again in the next. */
    void progressed(final int index) {
        this.next.add(index);
    }

    /** The sweeps the tasks' pushes stand for. */
    SweepCount sweeps() {
        return this.sweeps;
    }

    /** The task waits for key {@code key} ({@code -1}: for anything): out of the passes until it arrives. */
    void park(final int index, final int key, final BatchSink sink) {
        this.parked.park(index, key, sink);
    }

    /** How many task visits the tick made so far, over all its passes. */
    long visits() {
        return this.sweeps.visits();
    }
}
