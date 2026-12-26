package com.syaru.ae2craftingoptimizer.runtime.target;

import appeng.api.crafting.IPatternDetails;
import appeng.helpers.patternprovider.PatternProviderTarget;

/**
 * What a pattern provider pushes into where a craft that takes more of a fluid than one tank of the machine holds can go
 * into several of them ({@link #splits}): whole, or not at all while they have no room. Such a craft goes through the
 * provider's own push, one at a time; every other goes into {@link #plain}, AE2's own adapter, as without this.
 */
public interface SplitTarget extends PatternProviderTarget {
    /** AE2's own adapter. */
    PatternProviderTarget plain();

    /** Whether a craft of {@code details} goes into several tanks: one is too small for it, all of them are not. */
    boolean splits(IPatternDetails details);

    /** Whether the machine has room for all of {@code copy}, a craft that {@link #splits}, now. */
    boolean takes(CopyInputs copy);

    /** AE2's own adapter of {@code target}. */
    static PatternProviderTarget plain(PatternProviderTarget target) {
        return target instanceof SplitTarget split ? split.plain() : target;
    }

    /** Whether a craft of {@code details} goes into several tanks of {@code target}. */
    static boolean splits(PatternProviderTarget target, IPatternDetails details) {
        return target instanceof SplitTarget split && split.splits(details);
    }
}
