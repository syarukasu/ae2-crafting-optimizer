package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.KeyCounter;
import appeng.hooks.ticking.TickHandler;
import com.syaru.ae2craftingoptimizer.v3.exec.TickGuardState;

/**
 * The v3 {@link TickGuardState} on AE2's own crafting CPUs (AE2 and Advanced AE): every
 * {@code ICraftingProvider.pushPattern} call of {@code executeCrafting} goes through {@link #push}.
 *
 * <ul>
 *   <li>Same-tick negative cache: a provider that refused a push is not asked again in this tick.</li>
 *   <li>Slow-path budget: at most {@code aco.v3.slowPathTickBudget} real push calls per CPU and tick,
 *       however large the CPU's operation budget; pass compression replays are not push calls.</li>
 *   <li>Zero-progress exit: once the budget is spent every push returns false, the pass pushes nothing
 *       and AE2's own {@code tickCraftingLogic} loop stops.</li>
 * </ul>
 * <p>One guard per CPU logic, server thread only. A provider is keyed by its identity hash; a collision
 * can only delay a push to the next tick.</p>
 */
public final class CpuPushGuard {
    private final TickGuardState guard = new TickGuardState();
    private long tick = Long.MIN_VALUE;

    /** The redirected {@code provider.pushPattern(details, inputs)}. */
    public boolean push(ICraftingProvider provider, IPatternDetails details, KeyCounter[] inputs) {
        return push(provider, details, inputs, TickHandler.instance().getCurrentTick());
    }

    /** {@link #push} at server tick {@code serverTick} (fixtures). */
    public boolean push(ICraftingProvider provider, IPatternDetails details, KeyCounter[] inputs, long serverTick) {
        if (serverTick != tick) {
            tick = serverTick;
            guard.resetForTick();
        }
        long pair = (long) System.identityHashCode(provider) << 32;
        if (guard.isRejected(pair) || !guard.tryConsumeSlowPathBudget()) {
            countDiag(Diag.Counter.GUARD_SKIPS);
            return false;
        }
        boolean pushed = provider.pushPattern(details, inputs);
        if (!pushed) {
            guard.markRejected(pair);
        }
        return pushed;
    }

    /** Whether this tick's push budget is spent (fixtures). */
    public boolean exhausted() {
        return guard.isSlowPathBudgetExhausted();
    }

    private static void countDiag(Diag.Counter counter) {
        if (AcoFlags.ENABLE_DIAG) {
            Diag.add(counter, 1);
        }
    }
}
