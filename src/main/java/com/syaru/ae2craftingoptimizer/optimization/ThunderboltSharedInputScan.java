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
    public interface ToolReturnProbe {
        int aco$compareToolReturn(AEItemKey key);
    }

    public interface ToolReturnPattern {
        boolean aco$compareToolReturn(int slot, AEItemKey key);
    }

    private static final String EXTENSION =
            "com.moakiee.thunderbolt.core.crafting.batch.SharedBatchInputPattern";
    private static final String PROCESSING_INPUT = "appeng.crafting.pattern.AEProcessingPattern$Input";
    private static final boolean OWNED_FLOW = Boolean.getBoolean("aco.measure.ownedCraftingFlow");
    private static final boolean TOOL_COMPARISON = Boolean.getBoolean("aco.measure.thunderboltToolProbe");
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
                        && onlyProjection(AEItemKey.class.getName(), "ThunderboltReturnItemKeyInvoker")
                        && Mixins.getMixinsForClass(AEFluidKey.class.getName()).isEmpty();
            } catch (RuntimeException | LinkageError unavailable) {
                return false;
            }
        }
    }

    public static boolean onlyProjection(String target, String expected) {
        try {
            return Mixins.getMixinsForClass(target).stream().allMatch(mixin ->
                    mixin.getConfig().getName().equals("ae2_crafting_optimizer.mixins.json")
                            && mixin.getClassName().endsWith("." + expected));
        } catch (RuntimeException | LinkageError unavailable) {
            return false;
        }
    }

    private static final class ToolOwners {
        private static final boolean VERIFIED =
                onlyProjection(AEItemKey.class.getName(), "ThunderboltReturnItemKeyInvoker")
                && onlyProjection("appeng.crafting.pattern.AECraftingPattern$Input", "ThunderboltToolInputMixin")
                && onlyProjection(AECraftingPattern.class.getName(), "CraftingPatternExecutionRemainderMixin");
    }

    public static int compareTool(IPatternDetails.IInput input, AEKey key) {
        if (!TOOL_COMPARISON || !(input instanceof ToolReturnProbe probe)
                || !(key instanceof AEItemKey item) || !ToolOwners.VERIFIED) return -1;
        return probe.aco$compareToolReturn(item);
    }

    public static boolean scan(IPatternDetails.IInput[] inputs) {
        for (int slot = 0; slot < inputs.length; slot++) {
            var alternatives = inputs[slot].getPossibleInputs();
            for (var alternative : alternatives) {
                var key = alternative.what();
                // A previous remainder callback may have replaced the slot. Read it live.
                if (key == null) continue;
                var input = inputs[slot];
                if (OWNED_FLOW && ReturnOwners.VERIFIED && hasNoReturn(input, key)) continue;
                int comparison = compareTool(input, key);
                if (comparison > 0 || comparison < 0 && key.equals(input.getRemainingKey(key))) return true;
            }
        }
        return false;
    }
}
