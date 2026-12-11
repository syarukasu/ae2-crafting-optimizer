package com.syaru.ae2craftingoptimizer.runtime;

import com.syaru.ae2craftingoptimizer.api.BulkPort;

/**
 * A whole batch of one pattern into one pattern provider in one call, as {@code copies} calls of AE2's
 * {@code pushPattern} would leave it: the provider's targets are resolved once per tick
 * ({@link BulkTargets}); starting at the provider's round robin, each target is given an even share of
 * whole copies, then what is left goes to the targets that still take it ({@link TargetFill}). Should
 * no whole copy fit any more, one more copy goes to the first target that takes some of every key, its
 * remainder queued, as AE2 pushes a copy that does not fit whole. Anything queued leaves the provider
 * busy: the batch stops there, as AE2's next push would be refused. Nothing is lost or doubled: every
 * key of every copy counted as pushed is in a target or in the send list.
 */
public final class ProviderBulk {
    private final CopyInputs inputs;
    private final TargetFill fill;
    private BulkTargets targets = new BulkTargets();
    private long pushed;
    private int last;
    private int exhausted;

    /** Bulk pushes of {@code inputs}, a copy its owner fills anew before each push. */
    public ProviderBulk(CopyInputs inputs) {
        this.inputs = inputs;
        this.fill = new TargetFill(inputs);
    }

    /** Pushes up to {@code copies} copies of the inputs into {@code port}; returns the copies pushed. */
    public long push(BulkPort port, long copies, long tick) {
        pushed = 0L;
        long want = Math.min(copies, inputs.maxCopies());
        if (want <= 0L || port.aco$bulkBusy()) {
            return 0L;
        }
        targets = port.aco$bulkTargets(tick);
        if (targets.count() == 0) {
            return 0L;
        }
        last = -1;
        exhausted = 0;
        int start = Math.floorMod(port.aco$bulkRotation(), targets.count());
        fillAll(port, start, want);
        if (pushed > 0L) {
            port.aco$bulkPushed(targets.side(last), Math.floorMod(last - start, targets.count()) + 1);
        }
        return pushed;
    }

    /** The copies the last {@link #push} put into the provider so far, also when a target threw. */
    public long pushed() {
        return pushed;
    }

    private void fillAll(BulkPort port, int start, long want) {
        round(port, start, (want + targets.count() - 1) / targets.count(), want);
        round(port, start, want, want);
        if (pushed < want && !port.aco$bulkBusy()) {
            partial(port, start);
        }
    }

    private void round(BulkPort port, int start, long share, long want) {
        int count = targets.count();
        for (int offset = 0; offset < count && pushed < want && !port.aco$bulkBusy(); offset++) {
            int index = (start + offset) % count;
            if ((exhausted & (1 << index)) == 0) {
                long ask = Math.min(share, want - pushed);
                long got = fill.full(port, targets.target(index), targets.side(index), ask);
                note(index, got < ask, got);
            }
        }
    }

    private void partial(BulkPort port, int start) {
        int count = targets.count();
        for (int offset = 0; offset < count; offset++) {
            int index = (start + offset) % count;
            if (fill.acceptsAny(targets.target(index))) {
                fill.insert(port, targets.target(index), targets.side(index), 1L);
                note(index, true, 1L);
                return;
            }
        }
    }

    private void note(int index, boolean full, long got) {
        if (full) {
            exhausted |= 1 << index;
        }
        if (got > 0L) {
            pushed += got;
            last = index;
        }
    }
}
