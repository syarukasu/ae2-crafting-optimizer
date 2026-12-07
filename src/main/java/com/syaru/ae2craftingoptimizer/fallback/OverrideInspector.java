package com.syaru.ae2craftingoptimizer.fallback;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.KeyCounter;
import appeng.helpers.patternprovider.PatternProviderLogic;

/** Resolves the public Java entry owner once per concrete provider logic class. */
public final class OverrideInspector {
    private static final String ADVANCED = "net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogic";

    private static final ClassValue<Boolean> ROUTABLE = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            try {
                Class<?> push = type.getMethod("pushPattern", IPatternDetails.class, KeyCounter[].class)
                        .getDeclaringClass();
                return (push == PatternProviderLogic.class || push.getName().equals(ADVANCED)
                        && push.getClassLoader() == PatternProviderLogic.class.getClassLoader())
                        && type.getMethod("getCraftingLockedReason").getDeclaringClass() == push
                        && type.getMethod("isBlocking").getDeclaringClass() == push;
            } catch (NoSuchMethodException | SecurityException | LinkageError unavailable) {
                return false;
            }
        }
    };

    private OverrideInspector() {}

    public static boolean ownsProviderEntry(Class<?> type) {
        return ROUTABLE.get(type);
    }
}
