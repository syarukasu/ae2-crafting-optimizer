package com.syaru.ae2craftingoptimizer.runtime;

import com.syaru.ae2craftingoptimizer.v3.exec.TickGuardState;

/**
 * The v3 {@link TickGuardState} on AE2's own crafting CPUs (AE2 and Advanced AE), applied without
 * touching any call inside {@code executeCrafting}: the {@code ICraftingProvider.pushPattern} call stays
 * as compiled, so other mods may still redirect or wrap it.
 *
 * <ul>
 *   <li>Slow-path budget: {@code executeCrafting}'s {@code maxPatterns} is lowered to what the tick's
 *       budget ({@code aco.v3.slowPathTickBudget}) still allows, and the pass's pushes are charged at its
 *       end; pass compression replays are not push calls.</li>
 *   <li>Zero-progress exit: once the budget is spent the pass is cancelled at its head with 0 pushes, so
 *       AE2's own {@code tickCraftingLogic} loop stops.</li>
 *   <li>Same-tick negative cache: a pattern provider that refused a push is not asked again in this tick
 *       (answered at the head of {@code PatternProviderLogic.pushPattern}); a refusal is charged too.</li>
 * </ul>
 * <p>One guard per CPU logic, server thread only. A provider is keyed by its identity hash; a collision
 * can only delay a push to the next tick.</p>
 */
public final class CpuPushGuard {
    private final TickGuardState guard = new TickGuardState();
    private long tick = Long.MIN_VALUE;
    private int requested;

    /** {@code executeCrafting} HEAD at server tick {@code serverTick}: whether the pass may run at all. */
    public boolean allows(long serverTick) {
        roll(serverTick);
        return guard.slowPathRemaining() > 0;
    }

    /** {@code executeCrafting}'s {@code maxPatterns}, lowered to the pushes the tick still allows (at least 1). */
    public int clamp(int maxPatterns, long serverTick) {
        roll(serverTick);
        requested = maxPatterns;
        return Math.max(1, Math.min(maxPatterns, guard.slowPathRemaining()));
    }

    /**
     * The pass's {@code maxPatterns} before {@link #clamp}: the CPU's operation budget, which bounds
     * pass compression replays (they are not push calls).
     */
    public int requested() {
        return requested;
    }

    /**
     * {@code executeCrafting} HEAD, after {@link TaskGate#begin}: this guard answers the pass's
     * {@code PatternProviderLogic.pushPattern} calls until the pass ends.
     */
    public void open() {
        PassContext.guard(this);
    }

    /** {@code executeCrafting} RETURN: AE2's own push count of the pass. */
    public void spent(int pushes) {
        guard.consumeSlowPathBudget(pushes);
    }

    /** {@code PatternProviderLogic.pushPattern} HEAD: true when the push is answered false without a call. */
    public boolean refuses(Object provider) {
        boolean refused = guard.isRejected(key(provider)) || guard.slowPathRemaining() <= 0;
        if (refused && AcoFlags.ENABLE_DIAG) {
            Diag.add(Diag.Counter.GUARD_SKIPS, 1);
        }
        return refused;
    }

    /** {@code PatternProviderLogic.pushPattern} returned false: not asked again this tick. */
    public void refused(Object provider) {
        guard.markRejected(key(provider));
        guard.consumeSlowPathBudget(1);
    }

    /** Whether {@code provider} refused a push in this tick: pass compression must not replay into it. */
    public boolean isRejected(Object provider) {
        return guard.isRejected(key(provider));
    }

    /**
     * A pass compression replay into {@code provider} through {@code sink}: refused at once when the
     * provider refused in this tick; anything but a whole insert marks it refused for the rest of the
     * tick, as its send list now holds items or its target is full.
     */
    public InsertOutcome insertBatches(Object provider, DirectBatchSink sink, FlatPattern pattern, long copies) {
        if (provider != null && isRejected(provider)) {
            return InsertOutcome.REFUSED;
        }
        InsertOutcome outcome = sink.insertBatches(pattern, copies);
        if (outcome != InsertOutcome.COMPLETE && provider != null) {
            guard.markRejected(key(provider));
        }
        return outcome;
    }

    /** Whether this tick's push budget is spent (fixtures). */
    public boolean exhausted() {
        return guard.slowPathRemaining() <= 0;
    }

    private void roll(long serverTick) {
        if (serverTick != tick) {
            tick = serverTick;
            guard.resetForTick();
        }
    }

    private static long key(Object provider) {
        return (long) System.identityHashCode(provider) << 32;
    }
}
