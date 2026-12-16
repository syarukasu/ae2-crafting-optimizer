package com.syaru.ae2craftingoptimizer.compat;

import appeng.api.crafting.IPatternDetails;

/** Fixture access to AdvancedAE's bulk port for a stand-in provider (whose class is not AdvancedAE's). */
public final class AdvPortProbe {
    private AdvPortProbe() {
    }

    public static boolean admits(Object provider, IPatternDetails details) {
        return AdvPatternProviderPorts.admits(provider, details);
    }

    public static boolean keepsPush(Class<?> type) {
        return AdvPatternProviderPorts.keepsPush(type);
    }

    public static int afterCopies(int index, long copies) {
        return AdvPatternProviderPorts.afterCopies(index, copies);
    }
}
