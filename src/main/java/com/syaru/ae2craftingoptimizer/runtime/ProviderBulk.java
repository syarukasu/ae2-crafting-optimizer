package com.syaru.ae2craftingoptimizer.runtime;

import com.syaru.ae2craftingoptimizer.api.BulkPort;
import java.util.function.LongPredicate;

/**
 * A whole batch of one pattern into one pattern provider in one call, as {@code copies} calls of AE2's
 * {@code pushPattern} would leave it: the provider's targets are resolved once per tick
 * ({@link BulkTargets}); starting at the provider's round robin, the copies are dealt over the targets as AE2's push
 * per copy deals them, a pass of whole rounds at a time, each target's share in one insert ({@link FaceRounds}). Where
 * the next copy does not fit its target whole, it goes in part into a target that takes some of every key, its
 * remainder queued, as AE2 pushes a copy that does not fit whole; a target that takes none of some key is passed over.
 * Anything queued leaves the provider busy: the batch stops there, as AE2's next push would be refused. The provider is
 * left with AE2's send direction and round robin index after the last copy. Nothing is lost or doubled: every key of
 * every copy counted as pushed is in a target or in the send list.
 */
public final class ProviderBulk {
    private final CopyInputs inputs;
    private final TargetFill fill;
    private final FaceRounds rounds;
    private final LongPredicate reserve;
    private BulkTargets targets = new BulkTargets();

    /** Bulk pushes of {@code inputs}, a copy its owner fills anew before each push. */
    public ProviderBulk(CopyInputs inputs) {
        this(inputs, copies -> true);
    }

    /** The job supplies its debit once. An empty port or a full single face needs no debit or undo. */
    public ProviderBulk(CopyInputs inputs, LongPredicate reserve) {
        this.inputs = inputs;
        this.fill = new TargetFill(inputs);
        this.rounds = new FaceRounds(fill);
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
        long first = fill.chunk(targets, 0, want, false);
        if (first > 0L) {
            return reservedPush(port, want, first);
        }
        if (fill.acceptsAny(targets.target(0))) {
            return reservedPush(port, 1L, 1L);
        }
        finish(port, -1, want);
        return 0L;
    }

    private long reservedPush(BulkPort port, long want, long first) {
        return reserve.test(want) ? send(port, want, first) : 0L;
    }

    /** Every input was taken before the first MODULATE. Multiple faces keep AE2's round robin. */
    private long send(BulkPort port, long want, long first) {
        rounds.begin(targets.count());
        try {
            if (first > 0L) {
                rounds.put(port, targets, 0, first);
            }
            if (pushed() < want) {
                rounds.deal(port, targets, Math.floorMod(port.aco$bulkRotation(), targets.count()), want);
            }
        } catch (RuntimeException | Error failure) {
            finishInterrupted(port, want, failure);
            throw failure;
        }
        finish(port, rounds.last(), want);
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
    private void finishInterrupted(BulkPort port, long want, Throwable failure) {
        try {
            finish(port, port.aco$bulkBusy() ? rounds.attempted() : rounds.last(), want);
        } catch (RuntimeException | Error secondary) {
            if (secondary != failure) {
                failure.addSuppressed(secondary);
            }
        }
    }

    /**
     * AE2's state after its last push: send direction on {@code side}, the round robin index it leaves. Where the
     * provider took fewer than {@code want} copies and is not busy, AE2's next push looked at its targets and found
     * none: that push reduced the index modulo the target count before it was refused.
     */
    private void finish(BulkPort port, int side, long want) {
        int rotation = port.aco$bulkRotation();
        int count = targets.count();
        int after = pushed() > 0L ? rounds.rotation(rotation, count) : rotation;
        int index = pushed() < want && !port.aco$bulkBusy() ? Math.floorMod(after, count) : after;
        if (pushed() > 0L || index != rotation) {
            port.aco$bulkPushed(targets.side(Math.max(side, 0)), index - rotation);
        }
    }
}
