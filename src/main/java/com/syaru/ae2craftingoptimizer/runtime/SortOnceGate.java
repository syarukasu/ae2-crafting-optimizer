package com.syaru.ae2craftingoptimizer.runtime;

import java.util.Set;

/**
 * Fail-closed gate of {@code CraftingSortOnceMixin}: a mixin of another mod on AE2's crafting provider index (its
 * pattern set, its provider states or the index itself) may change how the set changes or is sorted, so the sorted
 * patterns are then sorted on every lookup again, as AE2 does. Read once, after every mod's mixins were applied.
 */
public final class SortOnceGate {
    private static final String ROOT = "appeng.me.service.helpers.NetworkCraftingProviders";
    /** The index's methods that change the pattern sets or read them sorted; the sets' own classes stay whole. */
    private static final Set<String> INDEX = Set.of("addProvider", "removeProvider", "getCraftingFor");

    private SortOnceGate() {
    }

    /** Whether the sorted patterns may be kept until the pattern set changes. */
    public static boolean open() {
        return Holder.OPEN;
    }

    private static final class Holder {
        static final boolean OPEN = !ForeignMixins.methodsVetoed(ROOT, INDEX) && !ForeignMixins.classVetoed(ROOT + "$PatternsForKey")
                && !ForeignMixins.classVetoed(ROOT + "$ProviderState");

        private Holder() {
        }
    }
}
