package com.syaru.ae2craftingoptimizer.compat.extendedae;

import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.ICraftingProvider;
import com.lhy.ae2utility.integration.ae2.NbtTearLogicAccess;
import com.syaru.ae2craftingoptimizer.runtime.ForeignMixins;

/**
 * AE2 Utility's NBT tear card (1.20.1.3): a provider that holds one takes inputs and gives back outputs that differ in
 * NBT from its patterns, which AE2 Utility tells AE2's own planning and CPU logic alone. An order such a provider serves
 * is AE2's; its hooks do nothing for any other. No class of the mod is loaded without them.
 */
public final class TearCards {
    private static final boolean ACTIVE = ForeignMixins.tearCards();

    private TearCards() {
    }

    /** Whether {@code provider} holds a tear card. */
    public static boolean holds(ICraftingProvider provider) {
        return ACTIVE && Cards.in(provider);
    }

    /** Whether any provider of {@code grid} holds one. */
    public static boolean on(IGrid grid) {
        if (ACTIVE) {
            for (IGridNode node : grid.getNodes()) {
                if (Cards.in(node.getService(ICraftingProvider.class))) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Linked only where AE2 Utility is there. */
    private static final class Cards {
        private Cards() {
        }

        static boolean in(ICraftingProvider provider) {
            return provider instanceof NbtTearLogicAccess access && !access.ae2utility$getEffectiveTearCardStack().isEmpty();
        }
    }
}
