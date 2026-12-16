package com.syaru.ae2craftingoptimizer.runtime;

import com.syaru.ae2craftingoptimizer.api.BulkPort;
import java.util.function.LongPredicate;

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
    private int attempted;
    private int exhausted;
    private final LongPredicate reserve;

    /** Bulk pushes of {@code inputs}, a copy its owner fills anew before each push. */
    public ProviderBulk(CopyInputs inputs) {
        this(inputs, copies -> true);
    }

    /** The job supplies its debit once. An empty port or a full single face needs no debit or undo. */
    public ProviderBulk(CopyInputs inputs, LongPredicate reserve) {
        this.inputs = inputs;
        this.fill = new TargetFill(inputs);
        this.reserve = reserve;
    }

    /** Pushes up to {@code copies} copies of the inputs into {@code port}; returns the copies pushed. */
    public long push(BulkPort port, long copies, long tick) {
        fill.reset();
        long want = Math.min(copies, inputs.maxCopies());
        if (want <= 0L || port.aco$bulkBusy()) {
            return 0L;
        }
        targets = port.aco$bulkTargets(tick);
        if (targets.count() == 0) {
            return 0L;
        }
        return targets.count() == 1 ? single(port, want) : reservedPush(port, want, 0L);
    }

    /** The usual first SIMULATE. A partial copy ends this push even if the target opens during MODULATE. */
    private long single(BulkPort port, long want) {
        long first = fill.chunk(targets.target(0), want);
        if (first > 0L) {
            return refusedAfter(port, want, reservedPush(port, want, first));
        }
        if (fill.acceptsAny(targets.target(0))) {
            return reservedPush(port, 1L, 1L);
        }
        port.aco$bulkRefused();
        return 0L;
    }

    /**
     * The batch into one target pushed {@code pushed} of {@code want} copies. Short of them with nothing
     * queued, the target took no further copy, not even in part: AE2's push per copy would have been called
     * once more and refused there, which the port is told of ({@link BulkPort#aco$bulkRefused}).
     */
    private long refusedAfter(BulkPort port, long want, long pushed) {
        if (pushed > 0L && pushed < want && !port.aco$bulkBusy()) {
            port.aco$bulkRefused();
        }
        return pushed;
    }

    private long reservedPush(BulkPort port, long want, long first) {
        return reserve.test(want) ? send(port, want, first) : 0L;
    }

    /** Every input was taken before the first MODULATE. Multiple faces keep the original round robin. */
    private long send(BulkPort port, long want, long first) {
        exhausted = 0;
        int start = Math.floorMod(port.aco$bulkRotation(), targets.count());
        try {
            if (first > 0L) {
                attempted = 0;
                fill.insert(port, targets, 0, first);
            }
            if (pushed() < want) {
                fillAll(port, start, want);
            }
        } catch (RuntimeException | Error failure) {
            finishInterrupted(port, start, failure);
            throw failure;
        }
        finish(port, start, fill.completedAt());
        return pushed();
    }

    /** The copies the last {@link #push} put into the provider so far, also when a target threw. */
    public long pushed() {
        return fill.delivered();
    }

    /**
     * The copies a target threw in while they were inserted, none of them counted as {@link #pushed}: 0
     * unless the last {@link #push} threw there.
     */
    public long strandedCopies() {
        return fill.stranded();
    }

    /** How many keys of the {@link #strandedCopies} the throwing insert began to hand over, in key order. */
    public int strandedKeys() {
        return fill.reached();
    }

    /** Earlier chunks are already committed, even if the next insert on the same side failed. */
    private void finishInterrupted(BulkPort port, int start, Throwable failure) {
        try {
            finish(port, start, port.aco$bulkBusy() ? attempted : fill.completedAt());
        } catch (RuntimeException | Error secondary) {
            if (secondary != failure) {
                failure.addSuppressed(secondary);
            }
        }
    }

    private void finish(BulkPort port, int start, int side) {
        if (pushed() > 0L) {
            int advance = Math.floorMod(fill.completedAt() - start, targets.count()) + 1;
            port.aco$bulkPushed(targets.side(side), advance, pushed());
        }
    }

    private void fillAll(BulkPort port, int start, long want) {
        round(port, start, 1L + (want - 1L) / targets.count(), want);
        round(port, start, want, want);
        if (pushed() < want && !port.aco$bulkBusy()) {
            partial(port, start);
        }
    }

    private void round(BulkPort port, int start, long share, long want) {
        int count = targets.count();
        for (int offset = 0; offset < count && pushed() < want && !port.aco$bulkBusy(); offset++) {
            int index = (start + offset) % count;
            if ((exhausted & (1 << index)) == 0) {
                long ask = Math.min(share, want - pushed());
                attempted = index;
                if (fill.full(port, targets, index, ask) < ask) {
                    exhausted |= 1 << index;
                }
            }
        }
    }

    private void partial(BulkPort port, int start) {
        int count = targets.count();
        for (int offset = 0; offset < count; offset++) {
            int index = (start + offset) % count;
            if (fill.acceptsAny(targets.target(index))) {
                attempted = index;
                fill.insert(port, targets, index, 1L);
                return;
            }
        }
    }
}
