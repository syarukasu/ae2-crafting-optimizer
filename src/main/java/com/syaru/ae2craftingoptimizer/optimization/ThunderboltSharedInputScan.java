package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.crafting.pattern.AECraftingPattern;
import appeng.crafting.pattern.AEProcessingPattern;
import com.syaru.ae2craftingoptimizer.integration.CraftingMaterialFlowOwnership;
import com.syaru.ae2craftingoptimizer.integration.OptionalAddonMixinContracts;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import java.util.Set;
import net.minecraftforge.fml.loading.FMLLoader;
import org.spongepowered.asm.mixin.Mixins;

/** Shares the native input array and elides checks with a proven constant answer. */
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
    private static final String ADVANCED_PROCESSING =
            "net.pedroksl.advanced_ae.common.patterns.AdvProcessingPattern";
    private static final String SHARED_INPUTS = "com.moakiee.thunderbolt.core.crafting.batch.SharedBatchInputs";
    private static final String CHEMICAL_KEY = "me.ramidzkh.mekae2.ae2.MekanismKey";
    private static final String ACO = "ae2_crafting_optimizer.mixins.json:";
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

    public static boolean supportsProcessingScan(IPatternDetails pattern) {
        return pattern instanceof AEProcessingPattern && OrderedExecutionFeatures.crafting()
                && ProcessingOwners.PATTERNS.get(pattern.getClass());
    }

    private static final class ProcessingOwners {
        private static final Set<String> SCAN = Set.of(ACO + "ThunderboltSharedInputScanMixin");
        private static final Set<String> BASE = Set.of(ACO + "NativeProcessingPatternCountedMemoMixin",
                ACO + "SparseProviderInputCopyMixin", "extendedae_plus.mixins.json:ae2.AEProcessingPatternMixin");
        private static final boolean NATIVE_SCAN = pinnedProcessingExtension()
                && ScopedTransformOwners.matchesPhysical(SHARED_INPUTS, SCAN, SCAN)
                && OptionalAddonMixinContracts.matchesClass("ae2", "appeng/api/stacks/GenericStack.class",
                        "e0e320d9b046c67fa7582c60b27ab6b99738ba82f0f5974dd3068e9eb20f9145")
                && ScopedTransformOwners.matchesPhysical(GenericStack.class.getName(), Set.of(), Set.of())
                && ScopedTransformOwners.matchesPhysical(AEProcessingPattern.class.getName(), Set.of(), BASE);
        private static final ClassValue<Boolean> PATTERNS = new ClassValue<>() {
            @Override
            protected Boolean computeValue(Class<?> type) {
                if (!NATIVE_SCAN || implementsSharedInputExtension(type)) return false;
                return type == AEProcessingPattern.class || CraftingMaterialFlowOwnership.hasPinnedAdvancedPattern()
                        && type.getSuperclass() == AEProcessingPattern.class && ADVANCED_PROCESSING.equals(type.getName())
                        && ScopedTransformOwners.matchesPhysical(ADVANCED_PROCESSING, Set.of(), Set.of());
            }
        };
        private static final ClassValue<Boolean> INPUTS = new ClassValue<>() {
            @Override
            protected Boolean computeValue(Class<?> type) {
                return type.getClassLoader() == AEProcessingPattern.class.getClassLoader()
                        && PROCESSING_INPUT.equals(type.getName())
                        && ScopedTransformOwners.matchesPhysical(PROCESSING_INPUT, Set.of(), Set.of());
            }
        };

        private static boolean pinnedProcessingExtension() {
            var loading = FMLLoader.getLoadingModList();
            return loading != null && (loading.getModFileById("extendedae_plus") == null
                    || OptionalAddonMixinContracts.matchesClass("extendedae_plus",
                            "com/extendedae_plus/mixin/ae2/AEProcessingPatternMixin.class",
                            "56a24b0836436dad809037d549a41b90bfee9f73d384b394d5b8042249dc8d11"));
        }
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
        return scan(inputs, false);
    }

    public static boolean scan(IPatternDetails.IInput[] inputs, boolean nativeProcessing) {
        var slotType = nativeProcessing ? inputs.getClass().getComponentType() : null;
        boolean canSkip = slotType != null && ProcessingOwners.INPUTS.get(slotType);
        for (int slot = 0; slot < inputs.length; slot++) {
            var original = inputs[slot];
            var alternatives = original.getPossibleInputs();
            if (canSkip && original.getClass() == slotType && alternatives.length == 1
                    && inputs[slot] == original && constantNonShared(alternatives[0])) {
                continue;
            }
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

    private static boolean constantNonShared(GenericStack alternative) {
        if (alternative == null) return false;
        var key = alternative.what();
        if (key == null) return true;
        var type = key.getClass();
        if (type == AEItemKey.class) return ItemOwner.UNCHANGED;
        if (type == AEFluidKey.class) return FluidOwner.UNCHANGED;
        return type.getClassLoader() == AEProcessingPattern.class.getClassLoader()
                && CHEMICAL_KEY.equals(type.getName()) && ChemicalOwner.UNCHANGED;
    }

    private static final class ItemOwner {
        private static final boolean UNCHANGED = ScopedTransformOwners.matchesPhysical(AEItemKey.class.getName(),
                Set.of(), Set.of(ACO + "ThunderboltReturnItemKeyInvoker"));
    }

    private static final class FluidOwner {
        private static final boolean UNCHANGED = ScopedTransformOwners.matchesPhysical(AEFluidKey.class.getName(),
                Set.of(), Set.of());
    }

    private static final class ChemicalOwner {
        // The pinned equals returns false for null before consulting the chemical stack.
        private static final boolean UNCHANGED = OptionalAddonMixinContracts.matchesClass("appmek",
                "me/ramidzkh/mekae2/ae2/MekanismKey.class",
                "3889d044b7aad373cb28b1698dabae5e663a9c76daf4dc71f2aef8c15a6a8e24")
                && ScopedTransformOwners.matchesPhysical(CHEMICAL_KEY, Set.of(), Set.of());
    }
}
