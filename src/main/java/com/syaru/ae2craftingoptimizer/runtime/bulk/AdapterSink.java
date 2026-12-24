package com.syaru.ae2craftingoptimizer.runtime.bulk;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.api.ProviderAccess;
import com.syaru.ae2craftingoptimizer.v3.core.FlatPattern;
import net.minecraft.core.Direction;

/**
 * {@link DirectBatchSink} over the AE2 adapter that the provider itself pushes into, on the provider's
 * side {@code side}. A remainder is handled as {@code PatternProviderLogic.pushPattern} handles one: it
 * joins the send list and the send list's side is set to {@code side}, so AE2's {@code sendStacksOut}
 * always finds a side for a non-empty send list.
 */
final class AdapterSink implements DirectBatchSink {
    private final ProviderAccess provider;
    private final PatternProviderTarget target;
    private final Direction side;
    private final long targetPos;
    private int reached;
    private IPatternDetails details;

    AdapterSink(ProviderAccess provider, PatternProviderTarget target, Direction side, long targetPos) {
        this.provider = provider;
        this.target = target;
        this.side = side;
        this.targetPos = targetPos;
    }

    /** The pattern this sink pushes, which AE2's {@code onPushPatternSuccess} is told of after each push. */
    AdapterSink pattern(IPatternDetails pushed) {
        this.details = pushed;
        return this;
    }

    /**
     * The largest batch whose every key fits the target now, or 0 while the provider's send list still
     * holds items or its node is not active ({@link PatternProviderPorts#idle}, AE2's gates of {@code pushPattern}):
     * a fast push never adds to a send list, so it cannot grow however large the operation
     * budget (a quantum computer's) is. The batch is also bounded so that no amount overflows a long.
     * Direct patterns have one key per AE key type ({@link FlatPatterns}), so their keys do not share the
     * target's space and the per-key probe is exact: the one target whose key types share one budget, an ME interface's
     * storage (3.0.2's Layer 3), takes direct patterns of a single key only ({@code SinkTargets#takes}).
     */
    @Override
    public long probeMaxBatches(FlatPattern pattern, long limit) {
        if (!PatternProviderPorts.idle(provider)) {
            return 0;
        }
        long copies = Math.min(limit, overflowCap(pattern));
        for (int i = 0; i < pattern.inputCount() && copies > 0; i++) {
            long fit = target.insert(pattern.inputKey(i), copies * pattern.inputPerExec(i), Actionable.SIMULATE);
            copies = Math.min(copies, fit / pattern.inputPerExec(i));
        }
        return copies > 0 && fitsExactly(pattern, copies) ? copies : 0;
    }

    private static long overflowCap(FlatPattern pattern) {
        long largest = 1;
        for (int i = 0; i < pattern.inputCount(); i++) {
            largest = Math.max(largest, pattern.inputPerExec(i));
        }
        return Long.MAX_VALUE / largest;
    }

    private boolean fitsExactly(FlatPattern pattern, long copies) {
        for (int i = 0; i < pattern.inputCount(); i++) {
            long amount = copies * pattern.inputPerExec(i);
            if (target.insert(pattern.inputKey(i), amount, Actionable.SIMULATE) != amount) {
                return false;
            }
        }
        return true;
    }

    /** The sink knows its side and AE2's provider would push now ({@link PatternProviderPorts#idle}). */
    @Override
    public boolean ready() {
        return side != null && PatternProviderPorts.idle(provider);
    }

    /**
     * Inserts {@code copies} copies. {@link DirectBatchSink.Outcome#REFUSED}, with nothing inserted or queued, when
     * the sink is not {@link #ready} or the first key is not taken at all. A remainder, which a successful
     * probe rules out, joins the send list on this sink's side ({@link DirectBatchSink.Outcome#PARTIAL_QUEUED}). The provider is
     * then left as AE2's push of the last copy leaves it ({@link #pushed}).
     */
    @Override
    public DirectBatchSink.Outcome insertBatches(FlatPattern pattern, long copies) {
        reached = 0;
        if (copies <= 0 || !ready()) {
            return DirectBatchSink.Outcome.REFUSED;
        }
        long first = copies * pattern.inputPerExec(0);
        reached = 1;
        long inserted = target.insert(pattern.inputKey(0), first, Actionable.MODULATE);
        if (inserted == 0) {
            return DirectBatchSink.Outcome.REFUSED;
        }
        DirectBatchSink.Outcome outcome = rest(pattern, copies, queueRemainder(pattern.inputKey(0), first, inserted));
        pushed();
        return outcome;
    }

    /** The keys after the first; whether every key went whole. */
    private DirectBatchSink.Outcome rest(FlatPattern pattern, long copies, boolean firstWhole) {
        boolean complete = firstWhole;
        for (int i = 1; i < pattern.inputCount(); i++) {
            long amount = copies * pattern.inputPerExec(i);
            reached = i + 1;
            complete &= queueRemainder(pattern.inputKey(i), amount, target.insert(pattern.inputKey(i), amount,
                    Actionable.MODULATE));
        }
        return complete ? DirectBatchSink.Outcome.COMPLETE : DirectBatchSink.Outcome.PARTIAL_QUEUED;
    }

    /**
     * As AE2's {@code pushPattern} after its push of a copy on its only active side: {@code onPushPatternSuccess} of the
     * pattern itself (with crafting locks off, which a direct sink requires, it resets the crafting lock), the send
     * direction set to this side and the send list sent out (a remainder may go at once; an empty list clears the
     * direction), and the round robin index AE2 leaves on one side: reduced modulo one, plus one.
     */
    private void pushed() {
        PatternProviderPorts.pushed(provider, details, side, 1 - provider.aco$roundRobin());
    }

    /** Set before each key's insert, so that it still names the key in flight should the target throw. */
    @Override
    public int keysReached() {
        return reached;
    }

    /** Queues what the target did not take on this sink's side; returns whether it took everything. */
    private boolean queueRemainder(AEKey key, long amount, long inserted) {
        if (inserted >= amount) {
            return true;
        }
        provider.aco$addToSendList(key, amount - inserted, side);
        return false;
    }

    @Override
    public long targetPos() {
        return targetPos;
    }
}
