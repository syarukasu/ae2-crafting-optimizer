package com.syaru.ae2craftingoptimizer.runtime;

import com.syaru.ae2craftingoptimizer.v3.exec.TickGuardState;

/**
 * The v3 {@link TickGuardState} on the jobs a CPU logic keeps itself (the slow path: plans with emitted
 * items, providers of other mods, logic classes other mods hook), applied without touching any call
 * inside {@code executeCrafting}: the {@code ICraftingProvider.pushPattern} call stays as compiled, so
 * other mods may still redirect or wrap it. Nothing caps how many patterns a tick pushes.
 *
 * <ul>
 *   <li>Busy provider: AE2's {@code executeCrafting} itself skips a provider whose send list holds items
 *       ({@code isBusy}) before every push.</li>
 *   <li>Same-tick negative cache: a {@code (provider, pattern)} pair that refused a push is not asked
 *       again in this tick (answered at the head of {@code PatternProviderLogic.pushPattern}); the
 *       provider's other patterns are.</li>
 *   <li>Zero-progress exit: AE2's {@code tickCraftingLogic} stops at a pass that pushes nothing.</li>
 * </ul>
 *
 * <p>One per CPU logic, server thread only. A pair is keyed by the identity hashes of the provider and
 * the pattern; both would have to collide at once for a push to wait a tick.</p>
 */
public final class PushRefusals {
    private final TickGuardState guard = new TickGuardState();
    private long tick = Long.MIN_VALUE;

    /** {@code executeCrafting} HEAD at server tick {@code serverTick}: this pass's pushes are answered here. */
    public void begin(long serverTick) {
        if (serverTick != tick) {
            tick = serverTick;
            guard.resetForTick();
        }
        PassContext.refusals(this);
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

    /** Whether the pair refused in this tick. */
    public boolean isRejected(Object provider, Object details) {
        return guard.isRejected(key(provider, details));
    }

    private static long key(Object provider, Object details) {
        return (long) System.identityHashCode(provider) << 32 | System.identityHashCode(details) & 0xFFFF_FFFFL;
    }
}
