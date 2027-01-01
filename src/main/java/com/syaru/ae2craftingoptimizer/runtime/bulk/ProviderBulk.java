package com.syaru.ae2craftingoptimizer.runtime.bulk;

import appeng.api.crafting.IPatternDetails;
import com.syaru.ae2craftingoptimizer.runtime.target.CopyInputs;
import java.util.function.LongPredicate;

/**
 * A whole batch of one pattern into one pattern provider in one call, as {@code copies} calls of AE2's
 * {@code pushPattern} would leave it: the provider's targets are resolved once per tick
 * ({@link BulkTargets}); starting at the provider's round robin, the copies are dealt over the targets as AE2's push
 * per copy deals them, a pass of whole rounds at a time, each target's share in one insert ({@link FaceRounds}). Where
 * the next copy does not fit its target whole, it goes in part into a target that takes some of every key, its
 * remainder queued, as AE2 pushes a copy that does not fit whole; a target that takes none of some key is passed over.
 * Anything queued leaves the provider busy: the batch stops there, as AE2's next push would be refused. The provider is
 * left with AE2's send direction and round robin index after the last copy, and AE2's {@code onPushPatternSuccess}.
 * A crafting lock bounds the copies ({@link BulkPort#aco$bulkLimit}: none while locked, one where a push locks it). In
 * blocking mode a target holding a pattern input is passed over, asked before each copy as AE2 asks
 * ({@link #blocking}). Nothing is lost or doubled: every key of every copy counted as pushed is in a target or in the
 * send list.
 */
public final class ProviderBulk {
    /** In place of the first chunk's copies: those of the deal. */
    private static final long DEALT = -1L;
    private final TargetFill fill;
    private final FaceRounds rounds;
    private final SureDeal deal;
    private final LongPredicate reserve;
    private BulkTargets targets = new BulkTargets();
    private IPatternDetails details;

    /** Bulk pushes of {@code inputs}, a copy its owner fills anew before each push. */
    public ProviderBulk(CopyInputs inputs) {
        this(inputs, copies -> true);
    }

    /** The job supplies its debit once. An empty port or a full single face needs no debit or undo. */
    public ProviderBulk(CopyInputs inputs, LongPredicate reserve) {
        TargetAnswers answers = new TargetAnswers(inputs);
        Handover done = new Handover();
        this.fill = new TargetFill(inputs, answers, done);
        this.rounds = new FaceRounds(fill);
        this.deal = new SureDeal(new SureFill(inputs, answers, done), answers, rounds);
        this.reserve = reserve;
    }

    /** Pushes up to {@code copies} copies of the inputs into {@code port}, a pattern no port's lock looks at. */
    public long push(BulkPort port, long copies, long tick) {
        return push(port, null, copies, tick);
    }

    /** Pushes up to {@code copies} copies of {@code pattern}'s inputs into {@code port}; returns the copies pushed. */
    public long push(BulkPort port, IPatternDetails pattern, long copies, long tick) {
        fill.reset();
        details = pattern;
        long want = Math.min(Math.min(copies, fill.inputs().maxCopies()), port.aco$bulkLimit());
        if (want <= 0L || port.aco$bulkBusy()) {
            return 0L;
        }
        targets = port.aco$bulkTargets(tick);
        return targets.count() == 0 ? 0L : route(port, want);
    }

    /** Blocking mode per copy; else one target with its first SIMULATE, or the round robin deal over several. */
    private long route(BulkPort port, long want) {
        if (port.aco$bulkBlocking()) {
            return reserve.test(want) ? blocking(port, want) : 0L;
        }
        long sure = targets.own(fill.inputs()) ? sure(port, want) : SureFill.UNTOLD;
        if (sure != SureFill.UNTOLD) {
            return sure;
        }
        return targets.count() == 1 ? single(port, want) : several(port, want);
    }

    /**
     * Machines that keep what they are given to themselves: what they take tells the copies AE2's push per copy gets in, so
     * that nothing is asked again after them ({@link SureDeal}). {@link SureFill#UNTOLD} where that cannot be told; nothing
     * went in then.
     */
    private long sure(BulkPort port, long want) {
        long dealt = deal.deal(targets, Math.floorMod(port.aco$bulkRotation(), targets.count()), want);
        if (dealt == 0L) {
            finish(port, -1, want);
        }
        return dealt <= 0L ? dealt : reservedPush(port, want, DEALT);
    }

    /**
     * Blocking mode: AE2's push per copy, each from the round robin index over the targets, passing over a target that
     * holds a pattern input. A target that took a copy holds one, so a push takes a copy per target at most, unless a
     * target shows none of what it took; two faces into one inventory are both passed over after one copy, as each is
     * asked before each copy. Each copy ends as AE2's push ends it.
     */
    private long blocking(BulkPort port, long want) {
        boolean took = true;
        while (took && pushed() < want && !port.aco$bulkBusy()) {
            took = blockingCopy(port);
        }
        return pushed();
    }

    /** One copy of AE2's push in blocking mode; whether a target took it. */
    private boolean blockingCopy(BulkPort port) {
        int count = targets.count();
        int rotation = port.aco$bulkRotation();
        int start = Math.floorMod(rotation, count);
        for (int i = 0; i < count; i++) {
            int index = (start + i) % count;
            if (!port.aco$bulkHolds(targets.target(index)) && fill.answers().acceptsAny(targets, index)) {
                fill.chunk(targets, index, 1L, fill.seated(index));
                fill.insert(port, targets, index, 1L);
                port.aco$bulkPushed(details, targets.side(index), start + i + 1 - rotation);
                return true;
            }
        }
        if (start != rotation) {
            port.aco$bulkRotated(start - rotation);
        }
        return false;
    }

    /** The usual first SIMULATE. A partial copy ends this push even if the target opens during MODULATE. */
    private long single(BulkPort port, long want) {
        if (fill.answers().refusesAgain(targets, 0, want)) {
            finish(port, -1, want);
            return 0L;
        }
        long first = fill.chunk(targets, 0, want, false);
        if (first > 0L) {
            return reservedPush(port, want, first);
        }
        if (fill.answers().acceptsAny(targets, 0)) {
            return reservedPush(port, 1L, 1L);
        }
        finish(port, -1, want);
        return 0L;
    }

    private long several(BulkPort port, long want) {
        rounds.begin(targets.count());
        if (!rounds.leave(targets, want)) {
            finish(port, -1, want);
            return 0L;
        }
        return reservedPush(port, want, 0L);
    }

    private long reservedPush(BulkPort port, long want, long first) {
        return reserve.test(want) ? send(port, want, first) : 0L;
    }

    /** Every input was taken before the first MODULATE. Multiple faces keep AE2's round robin. */
    private long send(BulkPort port, long want, long first) {
        if (targets.count() == 1 || first == DEALT) {
            rounds.begin(targets.count());
        }
        try {
            if (first == DEALT) {
                deal.put(port, targets);
            } else if (first <= 0L || !fills(port, want, first)) {
                rounds.deal(port, targets, Math.floorMod(port.aco$bulkRotation(), targets.count()), want);
            }
        } catch (RuntimeException | Error failure) {
            finishInterrupted(port, want, failure);
            throw failure;
        }
        finish(port, rounds.last(), want);
        return pushed();
    }

    /** The first chunk goes into the only target; whether that is all it takes: of the key it took all it had room for. */
    private boolean fills(BulkPort port, long want, long first) {
        int key = fill.emptied();
        rounds.put(port, targets, 0, first);
        return key >= 0 && first < want && !port.aco$bulkBusy() && fill.answers().full(targets, 0, key);
    }

    /** The copies the last {@link #push} put into the provider so far, also when a target threw. */
    public long pushed() {
        return fill.done().delivered();
    }

    /**
     * The copies a target threw in while they were inserted, none of them counted as {@link #pushed}: 0
     * unless the last {@link #push} threw there.
     */
    public long strandedCopies() {
        return fill.done().stranded();
    }

    /** How many keys of the {@link #strandedCopies} the throwing insert began to hand over, in key order. */
    public int strandedKeys() {
        return fill.done().reached();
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
     * AE2's state after its last push: {@code onPushPatternSuccess}, send direction on {@code side}, the round robin
     * index it leaves. Where the provider took fewer than {@code want} copies and is not busy, AE2's next push looked at
     * its targets and found none: that push reduced the index modulo the target count before it was refused, and did
     * nothing else.
     */
    private void finish(BulkPort port, int side, long want) {
        int rotation = port.aco$bulkRotation();
        int count = targets.count();
        int after = pushed() > 0L ? rounds.rotation(rotation, count) : rotation;
        int index = pushed() < want && !port.aco$bulkBusy() ? Math.floorMod(after, count) : after;
        if (pushed() > 0L) {
            port.aco$bulkPushed(details, targets.side(Math.max(side, 0)), index - rotation);
        } else if (index != rotation) {
            port.aco$bulkRotated(index - rotation);
        }
    }
}
