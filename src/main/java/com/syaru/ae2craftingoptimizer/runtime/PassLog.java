package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.crafting.IPatternDetails;
import com.syaru.ae2craftingoptimizer.api.TaskState;
import java.util.Arrays;

/**
 * The successful pushes of one executeCrafting pass, in order: provider, task and pattern per push.
 * A push that cannot be attributed to the current task taints the pass, which then stays vanilla.
 */
public final class PassLog {
    private static final int STRIDE = 3;

    private Object[] events = new Object[16 * STRIDE];
    private int size;
    private boolean tainted;
    private long startVersion;

    void reset(long version) {
        Arrays.fill(events, 0, size * STRIDE, null);
        size = 0;
        tainted = false;
        startVersion = version;
    }

    void add(Object provider, TaskState task, IPatternDetails pattern) {
        if ((size + 1) * STRIDE > events.length) {
            events = Arrays.copyOf(events, events.length * 2);
        }
        int base = size * STRIDE;
        events[base] = provider;
        events[base + 1] = task;
        events[base + 2] = pattern;
        size++;
    }

    void taint() {
        tainted = true;
    }

    public int size() {
        return size;
    }

    public boolean tainted() {
        return tainted;
    }

    /** CPU inventory version when the pass started. */
    public long startVersion() {
        return startVersion;
    }

    public Object provider(int index) {
        return events[index * STRIDE];
    }

    public TaskState task(int index) {
        return (TaskState) events[index * STRIDE + 1];
    }

    public IPatternDetails pattern(int index) {
        return (IPatternDetails) events[index * STRIDE + 2];
    }
}
