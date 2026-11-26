package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.crafting.IPatternDetails;
import appeng.crafting.pattern.AECraftingPattern;
import appeng.crafting.pattern.AEProcessingPattern;

/** Shares only the final native input-array reference within one Thunderbolt scan. */
public final class ThunderboltSharedInputScan {
    private static final String EXTENSION =
            "com.moakiee.thunderbolt.core.crafting.batch.SharedBatchInputPattern";
    private static final ClassValue<Boolean> NATIVE = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            return (type == AECraftingPattern.class || type == AEProcessingPattern.class)
                    && !implementsSharedInputExtension(type);
        }
    };

    private ThunderboltSharedInputScan() {}

    private static boolean implementsSharedInputExtension(Class<?> type) {
        for (Class<?> parent = type; parent != null; parent = parent.getSuperclass()) {
            for (Class<?> iface : parent.getInterfaces()) {
                if (iface.getName().equals(EXTENSION) || implementsSharedInputExtension(iface)) return true;
            }
        }
        return false;
    }

    public static boolean supports(IPatternDetails pattern) {
        return pattern != null && NATIVE.get(pattern.getClass());
    }

    public static boolean scan(IPatternDetails.IInput[] inputs) {
        for (int slot = 0; slot < inputs.length; slot++) {
            var alternatives = inputs[slot].getPossibleInputs();
            for (var alternative : alternatives) {
                var key = alternative.what();
                // A previous remainder callback may have replaced the slot. Read it live.
                if (key != null && key.equals(inputs[slot].getRemainingKey(key))) return true;
            }
        }
        return false;
    }
}
