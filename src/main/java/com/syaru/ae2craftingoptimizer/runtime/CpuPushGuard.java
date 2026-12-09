package com.syaru.ae2craftingoptimizer.runtime;

import com.syaru.ae2craftingoptimizer.v3.exec.TickGuardState;

/**
 * The v3 {@link TickGuardState} on AE2's own crafting CPUs (AE2 and Advanced AE), applied without
 * touching any call inside {@code executeCrafting}: the {@code ICraftingProvider.pushPattern} call stays
 * as compiled, so other mods may still redirect or wrap it. It never caps how many patterns a tick
 * pushes: {@code executeCrafting}'s {@code maxPatterns} is AE2's own, so a CPU never pushes less than
 * AE2 would.
 *
 * <ul>
 *   <li>Busy provider: AE2's {@code executeCrafting} itself skips a provider whose send list holds
 *       items ({@code isBusy}) before every push, and a pass compression replay never starts on one
 *       ({@link DirectBatchSink#ready}).</li>
 *   <li>Same-tick negative cache: a {@code (provider, pattern)} pair that refused a push is not asked
 *       again in this tick (answered at the head of {@code PatternProviderLogic.pushPattern}); the
 *       provider's other patterns are.</li>
 *   <li>Zero-progress exit: AE2's {@code tickCraftingLogic} stops at a pass that pushes nothing.</li>
 * </ul>
 * <p>One guard per CPU logic, server thread only. A pair is keyed by the identity hashes of the
 * provider and the pattern; both would have to collide at once for a push to wait a tick.</p>
 */
public final class CpuPushGuard {
    private final TickGuardState guard = new TickGuardState();
    private long tick = Long.MIN_VALUE;
    private int requested;

    /**
     * {@code executeCrafting} HEAD at server tick {@code serverTick}, after {@link TaskGate#begin}: the
     * pass's {@code maxPatterns} (the CPU's remaining operations, unchanged) bounds pass compression,
     * and this guard answers the pass's {@code PatternProviderLogic.pushPattern} calls until it ends.
     */
    public void begin(int maxPatterns, long serverTick) {
        if (serverTick != tick) {
            tick = serverTick;
            guard.resetForTick();
        }
        requested = maxPatterns;
        PassContext.guard(this);
    }

    /** The pass's {@code maxPatterns}: the CPU's operation budget, which bounds pass compression replays. */
    public int requested() {
        return requested;
    }

    /** {@code PatternProviderLogic.pushPattern} HEAD: true when the pair refused in this tick. */
    public boolean refuses(Object provider, Object details) {
        boolean refused = guard.isRejected(key(provider, details));
        if (refused && AcoFlags.ENABLE_DIAG) {
            Diag.add(Diag.Counter.GUARD_SKIPS, 1);
        }
        return refused;
    }

    /** {@code PatternProviderLogic.pushPattern} returned false: the pair is not asked again this tick. */
    public void refused(Object provider, Object details) {
        guard.markRejected(key(provider, details));
    }

    /** Whether the pair refused in this tick: pass compression must not replay into it. */
    public boolean isRejected(Object provider, Object details) {
        return guard.isRejected(key(provider, details));
    }

    /**
     * A pass compression replay of {@code details} into {@code provider} through {@code lane}'s sink:
     * refused at once when the pair refused in this tick; anything but a whole insert marks the pair
     * refused for the rest of the tick (its target is full, or its send list now holds items, which
     * makes the provider busy for every pattern).
     */
    public InsertOutcome insertBatches(Object provider, Object details, DispatchLane.FastBatch lane, long copies) {
        if (provider != null && isRejected(provider, details)) {
            return InsertOutcome.REFUSED;
        }
        InsertOutcome outcome = lane.sink().insertBatches(lane.pattern(), copies);
        if (outcome != InsertOutcome.COMPLETE && provider != null) {
            refused(provider, details);
        }
        return outcome;
    }

    private static long key(Object provider, Object details) {
        return (long) System.identityHashCode(provider) << 32 | System.identityHashCode(details) & 0xFFFF_FFFFL;
    }
}
