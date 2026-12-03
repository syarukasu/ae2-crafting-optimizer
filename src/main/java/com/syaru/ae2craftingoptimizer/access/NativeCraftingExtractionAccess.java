package com.syaru.ae2craftingoptimizer.access;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import net.minecraft.world.level.Level;

public interface NativeCraftingExtractionAccess {
    long NOT_HANDLED = Long.MIN_VALUE;

    /** Returns the number of whole templates, or declines before any inventory change. */
    long aco$extractWholeTemplates(AEKey key, long unit, long maximumTemplates);

    /** The ordinary CPU slot, for a certified native unordered record and fixed key. */
    long aco$extractOrderedItemTemplates(AEKey key, long unit, long maximumTemplates);

    /** Null declines before evaluating the input. A missing key is a completed empty selection. */
    default FixedTake aco$takeFixedProcessingInput(IPatternDetails.IInput input, AEKey key, long unit,
            long maximumTemplates, Level level) {
        return null;
    }

    record FixedTake(AEKey key, long copies) {
        public static final FixedTake MISSING = new FixedTake(null, 0);
    }
}
