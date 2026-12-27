package com.syaru.ae2craftingoptimizer.unified.plan;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.CraftingPlan;
import appeng.menu.me.crafting.CraftingPlanSummary;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.order.OrderAmounts;
import com.syaru.ae2craftingoptimizer.order.PlanSummary;
import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import java.math.BigInteger;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * AE2's summary of a plan beyond its int, for its confirm screen. AE2's own method makes it ({@code
 * CraftingPlanSummary.fromJob}), from a plan of the same crafts, so that a mod that hangs its own data on every summary
 * there finds this one too: AE2 Crafting Tree writes that data into the packet, and fails where there is none. The bytes and
 * rows it shows are then the exact summary's.
 */
final class ShownPlans {
    private ShownPlans() {
    }

    static CraftingPlanSummary of(BigPlan plan, PlanSummary summary, IGrid grid, IActionSource source) {
        CraftingPlanSummary exact = summary.toAe2();
        CraftingPlanSummary made = CraftingPlanSummary.fromJob(grid, source, outline(plan, summary.simulation()));
        if (made instanceof PlanSummary.Shown shown) {
            shown.aco$show(exact);
            return made;
        }
        return exact;
    }

    /** {@code plan}'s output and crafts as a plan of AE2's; no stock, so that AE2 asks the network for nothing. */
    private static CraftingPlan outline(BigPlan plan, boolean simulation) {
        Map<IPatternDetails, Long> times = new LinkedHashMap<>();
        for (Map.Entry<IPatternDetails, BigInteger> craft : plan.items().crafts().entrySet()) {
            times.put(craft.getKey(), AmountMath.minBigAndLong(craft.getValue(), Long.MAX_VALUE / largest(craft.getKey())));
        }
        return new CraftingPlan(new GenericStack(plan.what(), OrderAmounts.saturated(plan.amount())),
                OrderAmounts.saturated(plan.bytes()), simulation, plan.is(BigPlan.MULTIPLE_PATHS), new KeyCounter(),
                new KeyCounter(), new KeyCounter(), times);
    }

    /** The largest amount one craft of {@code pattern} takes or makes: its times that amount still is a long. */
    private static long largest(IPatternDetails pattern) {
        long largest = 1L;
        for (GenericStack output : pattern.getOutputs()) {
            largest = Math.max(largest, output.amount());
        }
        for (IPatternDetails.IInput input : pattern.getInputs()) {
            largest = Math.max(largest, AmountMath.saturatingMultiply(input.getMultiplier(), input.getPossibleInputs()[0].amount()));
        }
        return largest;
    }
}
