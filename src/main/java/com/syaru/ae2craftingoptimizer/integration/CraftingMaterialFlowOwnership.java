package com.syaru.ae2craftingoptimizer.integration;

import java.util.Set;
import org.spongepowered.asm.mixin.Mixins;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** Detects other applied owners of the helper and the stock mutation boundary. */
public final class CraftingMaterialFlowOwnership {
    private static final String ACO_CONFIG = "ae2_crafting_optimizer.mixins.json";
    private static final String FLOW = "CraftingCpuInputReadinessMixin";
    private static final Set<String> HELPER_MIXINS = Set.of(
            FLOW, "CraftingCpuHelperExecutionMixin", "CraftingCpuHelperEntryIterationMixin",
            "CraftingCpuHelperCalculationMemoMixin");
    private static final Set<String> INVENTORY_MIXINS = Set.of(
            "ListCraftingInventoryExactCountsMixin", "CraftingReadinessInventoryMixin");
    private static final Set<String> COUNTER_MIXINS = Set.of(
            "KeyCounterBigIntegerSidecarLifecycleMixin", "KeyCounterCalculationIndexMixin",
            "KeyCounterEntryIterationMixin", "KeyCounterExecutionIndexMixin",
            "NativeKeyCounterStockMixin", "ProcessingInputLookupMixin");
    public static final String CRAZY_TRACKER =
            "net.oktawia.crazyae2addons.mixins.resourcetracking.MixinCraftingCpuHelper";
    private static volatile boolean pinnedCrazyTracker;

    private CraftingMaterialFlowOwnership() {}

    public static void registerCrazyTracker(boolean pinned) {
        pinnedCrazyTracker = pinned;
    }

    /** Call after the transformed helper, stock and counter have been loaded. */
    public static boolean confirmed() {
        return Applied.CONFIRMED;
    }

    private static final class Applied {
        private static final boolean CONFIRMED = confirm();

        private static boolean confirm() {
            try {
                var helper = Mixins.getMixinsForClass("appeng.crafting.execution.CraftingCpuHelper");
                var inventory = Mixins.getMixinsForClass("appeng.crafting.inv.ListCraftingInventory");
                var counter = Mixins.getMixinsForClass("appeng.api.stacks.KeyCounter");
                return helper.stream().anyMatch(mixin -> isAco(mixin) && FLOW.equals(simpleName(mixin)))
                        && helper.stream().allMatch(mixin -> (isAco(mixin) && HELPER_MIXINS.contains(simpleName(mixin)))
                                || (pinnedCrazyTracker && CRAZY_TRACKER.equals(mixin.getClassName())))
                        && inventory.stream().anyMatch(mixin -> isAco(mixin)
                                && "ListCraftingInventoryExactCountsMixin".equals(simpleName(mixin)))
                        && inventory.stream().allMatch(mixin -> isAco(mixin)
                                && INVENTORY_MIXINS.contains(simpleName(mixin)))
                        && counter.stream().anyMatch(mixin -> isAco(mixin)
                                && "KeyCounterEntryIterationMixin".equals(simpleName(mixin)))
                        && counter.stream().allMatch(mixin -> isAco(mixin)
                                && COUNTER_MIXINS.contains(simpleName(mixin)));
            } catch (RuntimeException | LinkageError unavailable) {
                return false;
            }
        }
    }

    private static boolean isAco(IMixinInfo mixin) {
        return ACO_CONFIG.equals(mixin.getConfig().getName());
    }

    private static String simpleName(IMixinInfo mixin) {
        var name = mixin.getClassName();
        return name.substring(name.lastIndexOf('.') + 1);
    }
}
