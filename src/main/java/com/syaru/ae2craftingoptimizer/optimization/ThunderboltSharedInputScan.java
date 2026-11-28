package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.crafting.pattern.AECraftingPattern;
import appeng.crafting.pattern.AEProcessingPattern;
import org.spongepowered.asm.mixin.Mixins;

/** Shares only the final native input-array reference within one Thunderbolt scan. */
public final class ThunderboltSharedInputScan {
    private static final String EXTENSION =
            "com.moakiee.thunderbolt.core.crafting.batch.SharedBatchInputPattern";
    private static final String PROCESSING_INPUT = "appeng.crafting.pattern.AEProcessingPattern$Input";
    private static final boolean OWNED_FLOW = Boolean.getBoolean("aco.measure.ownedCraftingFlow");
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

    public static boolean hasNoReturn(IPatternDetails pattern, int slot, AEKey key) {
        if (!OWNED_FLOW || pattern == null || pattern.getClass() != AEProcessingPattern.class
                || !supports(pattern) || !ReturnOwners.VERIFIED) return false;
        var inputs = pattern.getInputs();
        return slot >= 0 && slot < inputs.length && hasNoReturn(inputs[slot], key);
    }

    private static boolean hasNoReturn(IPatternDetails.IInput input, AEKey key) {
        return input != null && input.getClass().getName().equals(PROCESSING_INPUT)
                && input.getClass().getClassLoader() == AEProcessingPattern.class.getClassLoader()
                && (key instanceof AEItemKey || key instanceof AEFluidKey || VerifiedChemicalKey.matches(key));
    }

    private static final class ReturnOwners {
        private static final boolean VERIFIED = verified();

        private static boolean verified() {
            try {
                return Mixins.getMixinsForClass(PROCESSING_INPUT).isEmpty()
                        && Mixins.getMixinsForClass(AEItemKey.class.getName()).isEmpty()
                        && Mixins.getMixinsForClass(AEFluidKey.class.getName()).isEmpty();
            } catch (RuntimeException | LinkageError unavailable) {
                return false;
            }
        }
    }

    public static boolean scan(IPatternDetails.IInput[] inputs) {
        for (int slot = 0; slot < inputs.length; slot++) {
            var alternatives = inputs[slot].getPossibleInputs();
            for (var alternative : alternatives) {
                var key = alternative.what();
                // A previous remainder callback may have replaced the slot. Read it live.
                if (key != null && !(OWNED_FLOW && ReturnOwners.VERIFIED && hasNoReturn(inputs[slot], key))
                        && key.equals(inputs[slot].getRemainingKey(key))) return true;
            }
        }
        return false;
    }
}
