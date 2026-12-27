package com.syaru.ae2craftingoptimizer.unified.submit;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.stacks.AEKey;
import com.google.common.collect.MapMaker;
import com.syaru.ae2craftingoptimizer.big.BigCounter;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.plan.SlotTakes;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import java.math.BigInteger;
import java.util.concurrent.ConcurrentMap;

/**
 * What the planner chose for each crafted pattern's input slots ({@link BigPlan.Items#slots}), handed to the job's
 * tasks ({@link SlotTakes}). A normal order's plan reaches its CPU as AE2's own {@code CraftingPlan}, so the choice is
 * kept beside the plan object itself (weakly, by identity) until the CPU takes the plan; a task whose pattern or count
 * the plan no longer holds as planned (another mod changed the plan) gets none, and its slots choose as AE2's CPU does.
 */
public final class PlanSlots {
    private static final ConcurrentMap<ICraftingPlan, BigPlan.Items> KEPT = new MapMaker().weakKeys().makeMap();

    private PlanSlots() {
    }

    /** Keeps {@code items}' slot choices beside {@code plan}, the normal order's plan built from them. */
    public static void keep(ICraftingPlan plan, BigPlan.Items items) {
        KEPT.put(plan, items);
    }

    /** The slot choices kept for {@code plan}'s task of {@code pattern}, crafted {@code times} times, or null. */
    static SlotTakes of(ICraftingPlan plan, IPatternDetails pattern, long times) {
        BigPlan.Items items = KEPT.get(plan);
        BigInteger planned = items == null ? null : items.crafts().get(pattern);
        return planned != null && planned.equals(BigInteger.valueOf(times)) ? takes(items, pattern) : null;
    }

    /** What {@code items} gave {@code pattern}'s input slots, over global key ids, or null where it gave nothing. */
    public static SlotTakes takes(BigPlan.Items items, IPatternDetails pattern) {
        BigCounter[] slots = items.slots().get(pattern);
        if (slots == null) {
            return null;
        }
        SlotTakes.Builder builder = new SlotTakes.Builder();
        for (int slot = 0; slot < slots.length; slot++) {
            for (Object2ObjectMap.Entry<AEKey, BigInteger> entry : slots[slot].entries()) {
                int id = KeyIndex.GLOBAL.idOf(entry.getKey());
                if (entry.getValue().signum() < 0) {
                    builder.add(SlotTakes.tools(slot), id, entry.getValue().negate());
                } else {
                    builder.add(slot, id, entry.getValue());
                }
            }
        }
        return builder.build();
    }
}
