package com.syaru.ae2craftingoptimizer.v3.exec;

import com.syaru.ae2craftingoptimizer.v3.config.AcoFlags;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

/**
 * Per-tick structural guard preventing 180s Watchdog hangs on high-ops CPUs / Quantum Computers,
 * without any cap on how many pushes a tick may make: a CPU never pushes fewer patterns than AE2 would.
 *
 * <p>A tick cannot spin on stalled targets because of three things only:
 * <ol>
 *   <li>A busy provider (items in its send list, {@code ICraftingProvider.isBusy}) is skipped as a
 *       whole: once seen busy it is not asked again in this tick ({@link #busyKey}).</li>
 *   <li>Same-tick negative cache: once a {@code (provider, pattern)} pair refuses a push, that pair is
 *       skipped for the rest of the tick with an O(1) probe; the provider's other patterns are still
 *       asked.</li>
 *   <li>Zero-progress early termination: a pass that pushes nothing ends the tick
 *       ({@link BatchExecutor}; AE2's own {@code tickCraftingLogic} loop on AE2 CPUs).</li>
 * </ol>
 * <p>Every pass that goes on pushed at least one execution and so spent one of the CPU's operations,
 * exactly as AE2's loop: the tick ends within the CPU's operation budget.</p>
 */
public final class TickGuardState {
    private final LongOpenHashSet rejected;

    /** Creates a reusable per-tick guard sized from {@link AcoFlags#NEGATIVE_CACHE_CAPACITY}. */
    public TickGuardState() {
        this(AcoFlags.NEGATIVE_CACHE_CAPACITY);
    }

    /**
     * Creates a reusable per-tick guard.
     *
     * @param expectedRejections initial size of the negative cache; it grows as needed, nothing is ever
     *        forgotten within a tick
     */
    public TickGuardState(final int expectedRejections) {
        this.rejected = new LongOpenHashSet(Math.max(16, expectedRejections));
    }

    /** Resets the guard at the start of each CPU tick. */
    public void resetForTick() {
        this.rejected.clear();
    }

    /**
     * Checks whether {@code key} refused in the current tick.
     *
     * @param key a {@link #pairKey} or a {@link #busyKey}
     * @return {@code true} if cached as refused
     */
    public boolean isRejected(final long key) {
        return this.rejected.contains(key);
    }

    /**
     * Marks {@code key} as refused for the remainder of the current tick.
     *
     * @param key a {@link #pairKey} or a {@link #busyKey}
     */
    public void markRejected(final long key) {
        this.rejected.add(key);
    }

    public int rejectedPairCount() {
        return this.rejected.size();
    }

    /**
     * The key of one {@code (provider, pattern)} pair: the provider id in the high and the pattern id in
     * the low 32 bits, the sign bit clear.
     *
     * @param providerId non-negative provider id
     * @param patternId pattern id
     * @return packed pair key
     */
    public static long pairKey(final int providerId, final int patternId) {
        return ((long) providerId & 0x7FFF_FFFFL) << 32 | patternId & 0xFFFF_FFFFL;
    }

    /**
     * The key of a whole provider seen busy: the sign bit set, so it never equals a {@link #pairKey}.
     *
     * @param providerIdentity the provider's identity (one value for all its patterns)
     * @return packed provider key
     */
    public static long busyKey(final int providerIdentity) {
        return Long.MIN_VALUE | providerIdentity & 0xFFFF_FFFFL;
    }
}
