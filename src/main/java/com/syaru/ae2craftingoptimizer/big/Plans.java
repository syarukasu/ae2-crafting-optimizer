package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.CraftingPlan;
import it.unimi.dsi.fastutil.objects.Object2LongLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import java.math.BigInteger;
import java.util.Map;

/** A long-safe plan as AE2's own {@link CraftingPlan}: field by field what AE2 computes. */
public final class Plans {
    private Plans() {
    }

    public static CraftingPlan toAe2(BigPlan plan) {
        if (!plan.is(BigPlan.LONG_SAFE)) {
            throw new IllegalArgumentException("only long-safe plans run on AE2");
        }
        Map<IPatternDetails, Long> crafts = new Object2LongLinkedOpenHashMap<>();
        for (Map.Entry<IPatternDetails, BigInteger> entry : plan.items().crafts().entrySet()) {
            crafts.put(entry.getKey(), entry.getValue().longValueExact());
        }
        return new CraftingPlan(new GenericStack(plan.what(), plan.amount().longValueExact()), plan.ae2Bytes(),
                plan.is(BigPlan.SIMULATION), plan.is(BigPlan.MULTIPLE_PATHS), counter(plan.items().used()),
                counter(plan.items().emitted()), counter(plan.items().missing()), crafts);
    }

    private static KeyCounter counter(BigCounter big) {
        KeyCounter counter = new KeyCounter();
        for (Object2ObjectMap.Entry<AEKey, BigInteger> entry : big.entries()) {
            counter.set(entry.getKey(), entry.getValue().longValueExact());
        }
        return counter;
    }
}
