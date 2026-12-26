package com.moakiee.thunderbolt.core.crafting.plan;

import appeng.api.networking.crafting.ICraftingPlan;

/** A plan only Thunderbolt's own CPUs may run. Compile-only signature of Thunderbolt 2.0.0-beta.2. Never bundled. */
public final class LoopCraftingPlan {
    private LoopCraftingPlan() {
    }

    public static ICraftingPlan wrapIfNeeded(ICraftingPlan plan) {
        throw new AssertionError();
    }
}
