package com.syaru.ae2craftingoptimizer.compat.machines;

import appeng.api.crafting.IPatternDetails;
import com.extendedae_plus.api.crafting.ScaledMolecularAssemblerPattern;
import com.extendedae_plus.util.crafting.StrictMolecularAssemblerPattern;
import com.syaru.ae2craftingoptimizer.runtime.audit.ForeignMixins;

/**
 * Patterns a push of which takes the power of a single craft: several crafts as one in ExtendedAE Plus' own assembler
 * matrix, where it hooks the CPU logic's push loop to say so (from 1.6.2). No class of the mod is loaded without it.
 */
public final class SingleCraftPower {
    private static final String SCALED = "com.extendedae_plus.api.crafting.ScaledMolecularAssemblerPattern";
    private static final boolean ACTIVE = ForeignMixins.singleCraftPower();

    private SingleCraftPower() {
    }

    /** How many crafts of {@code details} share the power of one; 1 for any other pattern. */
    public static long crafts(IPatternDetails details) {
        return ACTIVE && SCALED.equals(details.getClass().getName()) ? Scaled.crafts(details) : 1L;
    }

    /** Linked only for such a pattern. */
    private static final class Scaled {
        private Scaled() {
        }

        static long crafts(IPatternDetails details) {
            return details instanceof ScaledMolecularAssemblerPattern scaled
                    && scaled.getOriginal() instanceof StrictMolecularAssemblerPattern
                    ? Math.max(1L, scaled.getMultiplier()) : 1L;
        }
    }
}
