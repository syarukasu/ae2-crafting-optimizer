package com.syaru.ae2craftingoptimizer.runtime;

/**
 * Fail-closed gate of {@code CraftingSortOnceMixin}: a mixin of another mod on AE2's crafting provider index (its
 * pattern set, its provider states or the index itself) may change how the set changes or is sorted, so the sorted
 * patterns are then sorted on every lookup again, as AE2 does. Read once, after every mod's mixins were applied.
 */
public final class SortOnceGate {
    private static final String ROOT = "appeng.me.service.helpers.NetworkCraftingProviders";

    private SortOnceGate() {
    }

    /** Whether the sorted patterns may be kept until the pattern set changes. */
    public static boolean open() {
        return Holder.OPEN;
    }

    private static final class Holder {
        static final boolean OPEN = !ForeignMixins.classVetoed(ROOT) && !ForeignMixins.classVetoed(ROOT + "$PatternsForKey")
                && !ForeignMixins.classVetoed(ROOT + "$ProviderState");

        private Holder() {
        }
    }
}
