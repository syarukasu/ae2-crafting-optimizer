package com.moakiee.thunderbolt.core.crafting.plan;

import appeng.api.networking.crafting.ICraftingPlan;
import java.util.function.UnaryOperator;

/** As in Thunderbolt 2.0.0-beta.2, wrapping what a case says needs it. */
public final class LoopCraftingPlan {
    public static UnaryOperator<ICraftingPlan> wrap = plan -> plan;

    private LoopCraftingPlan() {
    }

    public static ICraftingPlan wrapIfNeeded(ICraftingPlan plan) {
        return wrap.apply(plan);
    }
}
