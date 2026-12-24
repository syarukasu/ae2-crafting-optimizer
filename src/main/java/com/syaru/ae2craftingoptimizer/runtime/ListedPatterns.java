package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.crafting.IPatternDetails;
import com.extendedae_plus.api.crafting.ScaledProcessingPattern;

/**
 * The pattern a provider lists for a pattern pushed to it: the pattern itself, or, for ExtendedAE Plus' several crafts of
 * a processing pattern as one ({@code ScaledProcessingPattern}), the pattern scaled. No class of the mod is loaded
 * without it.
 */
final class ListedPatterns {
    private static final String SCALED = "com.extendedae_plus.api.crafting.ScaledProcessingPattern";

    private ListedPatterns() {
    }

    static boolean scaled(IPatternDetails details) {
        return SCALED.equals(details.getClass().getName());
    }

    static IPatternDetails of(IPatternDetails details) {
        return scaled(details) ? Scaled.original(details) : details;
    }

    /** Linked only for such a pattern. */
    private static final class Scaled {
        private Scaled() {
        }

        static IPatternDetails original(IPatternDetails details) {
            return details instanceof ScaledProcessingPattern scaled ? scaled.getOriginal() : details;
        }
    }
}
