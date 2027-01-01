package com.syaru.ae2craftingoptimizer.runtime.bulk;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.runtime.target.CopyInputs;
import net.minecraft.core.Direction;

/**
 * A pattern provider that takes a whole batch of one pattern in one call ({@link ProviderBulk}): AE2's
 * own {@code PatternProviderLogic} and the subclasses that keep its push (a mixin), or a stand-in in
 * fixtures. The port answers for the gates of AE2's {@code pushPattern} and for the provider's state
 * after a push.
 */
public interface BulkPort {
    /**
     * Whether a bulk push of {@code details} may start: everything AE2's {@code pushPattern} requires before it looks
     * at a crafting lock (empty send list, active node, the pattern listed), a pattern whose external push is AE2's
     * plain one, and no crafting machine beside it whose answers could change while the copies go in. Its lock and
     * blocking mode are the push's own ({@link #aco$bulkLimit}, {@link #aco$bulkBlocking}). Otherwise the provider
     * keeps AE2's own push.
     */
    boolean aco$bulkReady(IPatternDetails details, long tick);

    /** Whether a push of {@code details}, a copy of it {@code inputs}, is sure to take nothing now; false where it is not known. */
    default boolean aco$bulkFull(CopyInputs inputs, IPatternDetails details, long tick, FullMark mark) {
        return false;
    }

    /** {@link #aco$bulkFull} by what the last push of {@code details} left in {@code mark} alone. */
    default boolean aco$stillFull(IPatternDetails details, long tick, FullMark mark) {
        return false;
    }

    /** The provider's targets in server tick {@code tick}, resolved at most once in it. */
    BulkTargets aco$bulkTargets(long tick);

    /**
     * The provider's own {@code pushPattern} in server tick {@code tick}, with every hook on it: where it looks up an adapter
     * it finds the one looked up in this tick already. A stand-in pushes as it does.
     */
    default boolean aco$push(IPatternDetails details, KeyCounter[] inputs, long tick) {
        return this instanceof ICraftingProvider provider && provider.pushPattern(details, inputs);
    }

    /** The adapter on {@code side} looked up now, as AE2's push does; null without one. */
    default PatternProviderTarget aco$look(Direction side) {
        return null;
    }

    /** AE2's round robin index: where the provider's next push starts among its targets. */
    int aco$bulkRotation();

    /** Whether the provider's send list holds items (AE2's {@code isBusy}). */
    boolean aco$bulkBusy();

    /** Queues what a target did not take, on that target's side, as AE2's push does. */
    void aco$bulkQueue(AEKey what, long amount, Direction side);

    /**
     * Ends a bulk push as AE2 ends each push: {@code onPushPatternSuccess(details)} (crafting lock reset, and set again
     * by a lock mode that locks on a push), send direction set to the last target pushed, send list sent out, and the
     * round robin moved {@code advance} targets on.
     */
    void aco$bulkPushed(IPatternDetails details, Direction side, int advance);

    /** A push that found no target took nothing; AE2's push still reduced the round robin index: it moves {@code advance}. */
    void aco$bulkRotated(int advance);

    /**
     * The copies the provider's crafting lock lets one push take, as AE2's push per copy would: none while it is
     * locked, one where its lock mode locks on a push ({@code onPushPatternSuccess} locks it after that copy), else
     * any number.
     */
    default long aco$bulkLimit() {
        return Long.MAX_VALUE;
    }

    /**
     * Whether another mod's hooks act on the first and last copy of a run of pushes: those two go through the provider's
     * own {@code pushPattern}, a bulk push stands for the copies between them.
     */
    default boolean aco$bulkEdged(IPatternDetails details) {
        return false;
    }

    /** {@code times} copies more of the last bulk push, for hooks that count each push ({@code PushHooks#counts}). */
    default void aco$bulkRepeated(IPatternDetails details, long times) {
        // Nothing counts the copies of a bulk push.
    }

    /** Whether the provider is in blocking mode: AE2's push passes over a target that holds a pattern input. */
    default boolean aco$bulkBlocking() {
        return false;
    }

    /** Whether {@code target} holds an input of one of the provider's patterns (AE2's {@code containsPatternInput}). */
    default boolean aco$bulkHolds(PatternProviderTarget target) {
        return false;
    }
}
