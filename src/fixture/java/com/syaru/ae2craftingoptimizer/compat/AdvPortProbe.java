package com.syaru.ae2craftingoptimizer.compat;

import appeng.api.crafting.IPatternDetails;
import com.syaru.ae2craftingoptimizer.runtime.BulkTargets;

/** Fixture access to AdvancedAE's bulk port for a stand-in provider (whose class is not AdvancedAE's). */
public final class AdvPortProbe {
    private AdvPortProbe() {
    }

    public static boolean admits(Object provider, IPatternDetails details, BulkTargets targets) {
        return AdvPatternProviderPorts.admits(provider, details, targets);
    }

    public static boolean keepsPush(Class<?> type) {
        return AdvPatternProviderPorts.keepsPush(type);
    }

    public static int afterCopies(int index, long copies) {
        return AdvPatternProviderPorts.afterCopies(index, copies);
    }
}
