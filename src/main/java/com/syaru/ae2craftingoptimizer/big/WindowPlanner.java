package com.syaru.ae2craftingoptimizer.big;

import appeng.api.networking.crafting.ICraftingService;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import java.math.BigInteger;
import net.minecraft.world.level.Level;

/**
 * Chooses the next window of a big order: the largest amount, at most what is left and at most a long,
 * whose plan on AE2's view of the network is long-safe, complete and fits the CPU. That plan equals
 * AE2's own, so AE2 runs it unchanged. When not even one item has such a plan, the reason decides:
 * missing items wait, a plan beyond a long stages the requested item's direct inputs first.
 */
public final class WindowPlanner {
    private static final BigInteger LONG_MAX = BigInteger.valueOf(Long.MAX_VALUE);
    private final ICraftingService service;
    private final Level level;
    private final long budget;

    public WindowPlanner(ICraftingService service, Level level, long budget) {
        this.service = service;
        this.level = level;
        this.budget = budget;
    }

    public Window plan(KeyCounter stock, AEKey what, BigInteger remaining, long freeBytes) {
        BigInteger top = remaining.min(LONG_MAX);
        BigPlan full = attempt(stock, what, top);
        BigPlan found = fits(full, freeBytes) ? full : search(stock, what, top, freeBytes);
        return found != null ? Window.of(Window.RUN, found) : blocked(stock, what, freeBytes);
    }

    /** AE2's CRAFT_LESS bit search for the largest amount below {@code top} whose plan fits. */
    private BigPlan search(KeyCounter stock, AEKey what, BigInteger top, long freeBytes) {
        BigInteger success = BigInteger.ZERO;
        BigPlan found = null;
        for (int bit = top.bitLength() - 1; bit >= 0; bit--) {
            BigInteger test = success.setBit(bit);
            BigPlan plan = test.compareTo(top) < 0 ? attempt(stock, what, test) : null;
            if (plan != null && fits(plan, freeBytes)) {
                success = test;
                found = plan;
            }
        }
        return found;
    }

    private BigPlan attempt(KeyCounter stock, AEKey what, BigInteger amount) {
        return new BigCalculation(service, level, BigStock.of(stock), what).run(amount, false, budget);
    }

    private static boolean fits(BigPlan plan, long freeBytes) {
        return plan.is(BigPlan.LONG_SAFE) && !plan.is(BigPlan.SIMULATION) && plan.ae2Bytes() <= freeBytes;
    }

    /** Why a single item has no window. */
    private Window blocked(KeyCounter stock, AEKey what, long freeBytes) {
        BigPlan one = attempt(stock, what, BigInteger.ONE);
        if (one.is(BigPlan.TOO_COMPLEX)) {
            return Window.of(Window.TOO_COMPLEX, one);
        }
        if (!one.is(BigPlan.LONG_SAFE)) {
            return stage(stock, one);
        }
        if (one.is(BigPlan.SIMULATION)) {
            return Window.of(Window.MISSING, one);
        }
        return Window.of(one.ae2Bytes() > freeBytes ? Window.CPU_TOO_SMALL : Window.RUN, one);
    }

    /** One craft is beyond a long: make what it takes directly, less what the network has, first. */
    private static Window stage(KeyCounter stock, BigPlan one) {
        BigCounter needs = new BigCounter();
        for (Object2ObjectMap.Entry<AEKey, BigInteger> entry : one.items().rootNeeds().entries()) {
            BigInteger lacking = entry.getValue().subtract(BigInteger.valueOf(stock.get(entry.getKey())));
            if (lacking.signum() > 0) {
                needs.add(entry.getKey(), lacking);
            }
        }
        boolean stageable = !needs.isEmpty() && !needs.wide();
        return new Window(stageable ? Window.STAGE : Window.UNSTAGEABLE, one, needs);
    }
}
