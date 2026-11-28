package com.syaru.ae2craftingoptimizer.integration;

import java.util.HashSet;
import java.util.Set;

/** Detects other applied owners of the helper and the stock mutation boundary. */
public final class CraftingMaterialFlowOwnership {
    private static final String ACO_CONFIG = "ae2_crafting_optimizer.mixins.json:";
    private static final String FLOW = "CraftingCpuInputReadinessMixin";
    private static final Set<String> HELPER_MIXINS = Set.of(
            FLOW, "CraftingCpuHelperExecutionMixin", "CraftingCpuHelperEntryIterationMixin",
            "CraftingCpuHelperCalculationMemoMixin", "NativeCraftingSlotExtractionMixin");
    private static final Set<String> INVENTORY_MIXINS = Set.of(
            "ListCraftingInventoryExactCountsMixin", "CraftingReadinessInventoryMixin");
    private static final Set<String> COUNTER_MIXINS = Set.of(
            "KeyCounterBigIntegerSidecarLifecycleMixin", "KeyCounterCalculationIndexMixin",
            "KeyCounterEntryIterationMixin", "KeyCounterExecutionIndexMixin",
            "NativeKeyCounterStockMixin", "ProcessingInputLookupMixin");
    public static final String CRAZY_TRACKER =
            "net.oktawia.crazyae2addons.mixins.resourcetracking.MixinCraftingCpuHelper";
    private static volatile boolean pinnedCrazyTracker;
    private static volatile boolean pinnedAdvancedPattern;

    private CraftingMaterialFlowOwnership() {}

    public static void registerCrazyTracker(boolean pinned) {
        pinnedCrazyTracker = pinned;
    }

    public static void registerAdvancedPattern(boolean pinned) {
        pinnedAdvancedPattern = pinned;
    }

    public static boolean hasPinnedAdvancedPattern() {
        return pinnedAdvancedPattern;
    }

    /** Call after the transformed helper, stock and counter have been loaded. */
    public static boolean confirmed() {
        return Applied.CONFIRMED;
    }

    private static final class Applied {
        private static final boolean CONFIRMED = confirm();

        private static boolean confirm() {
            var helpers = acoOwners(HELPER_MIXINS);
            if (pinnedCrazyTracker) helpers.add("mixins.crazyae2addons.json:resourcetracking.MixinCraftingCpuHelper");
            return AppliedMixinOwners.matches("appeng.crafting.execution.CraftingCpuHelper", Set.of(ACO_CONFIG + FLOW), helpers)
                    && AppliedMixinOwners.matches("appeng.crafting.inv.ListCraftingInventory",
                            Set.of(ACO_CONFIG + "ListCraftingInventoryExactCountsMixin"), acoOwners(INVENTORY_MIXINS))
                    && AppliedMixinOwners.matches("appeng.api.stacks.KeyCounter",
                            Set.of(ACO_CONFIG + "KeyCounterEntryIterationMixin"), acoOwners(COUNTER_MIXINS));
        }
    }

    private static Set<String> acoOwners(Set<String> mixins) {
        var owners = new HashSet<String>();
        for (String mixin : mixins) owners.add(ACO_CONFIG + mixin);
        return owners;
    }
}
