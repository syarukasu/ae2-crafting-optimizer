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
    private static volatile boolean pinnedOrderedItemSlot;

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

    /** Only the stock read, whole-template arithmetic and native inventory extraction are replaced. */
    public static boolean orderedItemSlotConfirmed() {
        return pinnedOrderedItemSlot && SlotOwners.CONFIRMED;
    }

    public static void registerOrderedItemSlot() {
        pinnedOrderedItemSlot = true;
    }

    public static boolean orderedItemKeyConfirmed() {
        return ItemRead.CONFIRMED;
    }

    public static boolean orderedFluidKeyConfirmed() {
        return FluidRead.CONFIRMED;
    }

    public static boolean orderedItemRecordsConfirmed() {
        return RecordRead.CONFIRMED;
    }

    public static boolean directCandidateReadConfirmed() {
        return DirectCandidateRead.CONFIRMED;
    }

    public static boolean orderedItemMutationConfirmed() {
        return orderedItemSlotConfirmed() && ItemMutation.CONFIRMED;
    }

    public static boolean closedFluidRollback() {
        return orderedItemMutationConfirmed() && FluidRollback.CONFIRMED;
    }

    public static boolean closedAdvancedFluidRollback() {
        return QuietAdvancedCpu.CONFIRMED && closedFluidRollback();
    }

    public static boolean closedAdvancedOrdinaryWaves() {
        return orderedItemMutationConfirmed() && QuietOrdinaryWaves.CPU && QuietOrdinaryWaves.HELPER;
    }

    public static boolean closedAdvancedRefill() {
        return confirmed() && QuietOrdinaryWaves.CPU && QuietOrdinaryWaves.HELPER;
    }

    public static boolean advancedAqePresent() {
        return net.minecraftforge.fml.ModList.get().isLoaded("advanced_quantum_engineering");
    }

    private static final class QuietOrdinaryWaves {
        private static final String AQE = "advanced_quantum_engineering";
        private static final String LOGIC = "com/syaru/advancedquantumengineering/mixin/";
        private static final boolean CPU = cpuOwner();
        private static final boolean HELPER = helperOwner();

        private static boolean cpuOwner() {
            var owners = QuietAdvancedCpu.allowed();
            // This ACO mixin handles exact jobs and unread persisted state. The
            // ordinary-wave entry has already excluded both before asking for ownership.
            owners.add(ACO_CONFIG + "AdvancedAeWideLogicMixin");
            if (advancedAqePresent()) {
                if (!OptionalAddonMixinContracts.matchesClass(AQE, LOGIC + "AdvCraftingExactLogicMixin.class",
                            "b062517a8b81574f6d7210c9b42edaebcb749574f9aa55e693bc3dc023029325")
                        || !OptionalAddonMixinContracts.matchesClass(AQE, LOGIC + "AdvCountedLongLogicMixin.class",
                            "c56cd4a6bb807ec29db7353a365fa8591a5dff7613012e590a7063120db6a950")
                        || !OptionalAddonMixinContracts.matchesClass(AQE, LOGIC + "AdvCraftingCPUClusterMixin.class",
                            "c4d8fddda8cc3540a2a49d96dd1fce94f231ee979bdb519031a20e474473acf0")) return false;
                owners.add("advanced_quantum_engineering.mixins.json:AdvCraftingExactLogicMixin");
                owners.add("advanced_quantum_engineering.mixins.json:AdvCountedLongLogicMixin");
            }
            return ScopedTransformOwners.matchesPhysical(QuietAdvancedCpu.CPU,
                    acoOwners(Set.of(QuietAdvancedCpu.READY)), owners)
                    && OptionalAddonMixinContracts.matchesClass("ae2", "appeng/hooks/ticking/TickHandler.class",
                            "ee0faacee4df02c9817beeaff7b27c1ca4dfd87f0e0aaae7573ee060e16b876")
                    && ScopedTransformOwners.matchesPhysical("appeng.hooks.ticking.TickHandler", Set.of(), Set.of());
        }

        private static boolean helperOwner() {
            var owners = acoOwners(HELPER_MIXINS);
            // The pinned tracker observes tryExtractInitialItems, outside the execution loop.
            if (pinnedCrazyTracker) owners.add("mixins.crazyae2addons.json:resourcetracking.MixinCraftingCpuHelper");
            return ScopedTransformOwners.matchesPhysical("appeng.crafting.execution.CraftingCpuHelper",
                    Set.of(ACO_CONFIG + FLOW), owners)
                    && ScopedTransformOwners.matchesPhysical("appeng.api.stacks.AEKey", Set.of(), Set.of());
        }
    }

    private static final class QuietAdvancedCpu {
        private static final String CPU = "net.pedroksl.advanced_ae.common.logic.AdvCraftingCPULogic";
        private static final String READY = "AdvancedAeInputReadinessMixin";
        static final boolean CONFIRMED = ScopedTransformOwners.matchesPhysical(CPU, acoOwners(Set.of(READY)), allowed())
                && OptionalAddonMixinContracts.matchesClass("ae2", "appeng/hooks/ticking/TickHandler.class",
                        "ee0faacee4df02c9817beeaff7b27c1ca4dfd87f0e0aaae7573ee060e16b876")
                && ScopedTransformOwners.matchesPhysical("appeng.hooks.ticking.TickHandler", Set.of(), Set.of());

        private static Set<String> allowed() {
            var owners = acoOwners(Set.of(READY, "AdvancedAeCraftingCpuExecutionMixin", "ThunderboltGtOriginMixin",
                        "FactorySessionProviderScanMixin", "AdvancedAeProviderTransferHandoffMixin",
                        "AdvancedAeCraftingOutputTraceMixin"));
            if (OptionalAddonMixinContracts.matchesClass("thunderbolt",
                    "com/moakiee/thunderbolt/mixin/compat/advancedae/AdvCraftingCpuLogicBatchMixin.class",
                    "369abac808a800209fc126896db6220c1ae9ae061b294ac4827b8634fd1c3579")) {
                owners.add("thunderbolt.mixins.json:compat.advancedae.AdvCraftingCpuLogicBatchMixin");
            }
            return owners;
        }
    }

    private static final class FluidRollback {
        static final boolean CONFIRMED = ScopedTransformOwners.matchesPhysical(
                "appeng.crafting.execution.CraftingCpuHelper", Set.of(ACO_CONFIG + FLOW), acoOwners(HELPER_MIXINS))
                && ScopedTransformOwners.matchesPhysical("appeng.api.stacks.AEKey", Set.of(), Set.of());
    }

    private static final class ItemMutation {
        static final boolean CONFIRMED = ScopedTransformOwners.matchesPhysical("appeng.api.stacks.KeyCounter",
                Set.of(ACO_CONFIG + "KeyCounterExecutionIndexMixin"), acoOwners(COUNTER_MIXINS));
    }

    /** Reusing a template also needs known consumers. Failure only requests a fresh value for each delivery. */
    public static boolean orderedTemplateConsumersConfirmed() { return TemplateConsumers.CONFIRMED; }

    private static final class TemplateConsumers {
        private static final boolean CONFIRMED = confirm();
        private static boolean confirm() {
            var helpers = acoOwners(HELPER_MIXINS);
            if (pinnedCrazyTracker) helpers.add("mixins.crazyae2addons.json:resourcetracking.MixinCraftingCpuHelper");
            return ScopedTransformOwners.matchesPhysical("appeng.crafting.execution.CraftingCpuHelper",
                    Set.of(ACO_CONFIG + "NativeCraftingSlotExtractionMixin"), helpers);
        }
    }

    private static final class SlotOwners {
        private static final boolean CONFIRMED = confirm();

        private static boolean confirm() {
            var helpers = acoOwners(HELPER_MIXINS);
            if (pinnedCrazyTracker) helpers.add("mixins.crazyae2addons.json:resourcetracking.MixinCraftingCpuHelper");
            return ScopedTransformOwners.matchesPhysical("appeng.crafting.execution.CraftingCpuHelper",
                            Set.of(ACO_CONFIG + "NativeCraftingSlotExtractionMixin"), helpers)
                    && ScopedTransformOwners.matchesPhysical("appeng.crafting.execution.InputTemplate", Set.of(), Set.of())
                    && ScopedTransformOwners.matchesPhysical("appeng.crafting.inv.ListCraftingInventory",
                            Set.of(ACO_CONFIG + "ListCraftingInventoryExactCountsMixin"), acoOwners(INVENTORY_MIXINS))
                    && ScopedTransformOwners.matchesPhysical("appeng.api.stacks.KeyCounter",
                            Set.of(ACO_CONFIG + "KeyCounterEntryIterationMixin"), acoOwners(COUNTER_MIXINS));
        }
    }

    // First use of an empty inventory, a fluid, or a fuzzy group must not permanently disable ordinary item slots.
    private static final class ItemRead {
        static final boolean CONFIRMED = stock("appeng.api.stacks.AEItemKey", "ThunderboltReturnItemKeyInvoker")
                && stock("it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap");
    }

    private static final class FluidRead {
        static final boolean CONFIRMED = stock("appeng.api.stacks.AEFluidKey")
                && stock("it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap");
    }

    private static final class RecordRead {
        static final boolean CONFIRMED = stock("appeng.api.stacks.VariantCounter", "NativeVariantCounterStockMixin")
                && stock("appeng.api.stacks.VariantCounter$UnorderedVariantMap", "SparseProviderRecordCopyMixin")
                && stock("appeng.api.stacks.AEKey2LongMap$OpenHashMap", "UnorderedCraftingCandidatesMixin")
                && stock("it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap");
    }

    private static final class DirectCandidateRead {
        private static final boolean CONFIRMED = RecordRead.CONFIRMED
                && OptionalAddonMixinContracts.matchesClass("ae2", "appeng/api/stacks/KeyCounter.class",
                        "258f11fbc64f46612ccaf811ebf207c882cb6d1d8f2d0afc4a58887289c62d66")
                && OptionalAddonMixinContracts.matchesClass("ae2", "appeng/api/stacks/VariantCounter$UnorderedVariantMap.class",
                        "ba9f9da3e2a8f66295f67cc525544a98145526d2937a97d7aaeadbb712d3866e")
                && ScopedTransformOwners.matchesPhysical("appeng.api.stacks.KeyCounter",
                        Set.of(ACO_CONFIG + "KeyCounterEntryIterationMixin"), acoOwners(COUNTER_MIXINS));
    }

    private static boolean stock(String type, String... permittedMixins) {
        return ScopedTransformOwners.matchesPhysical(type, Set.of(), acoOwners(Set.of(permittedMixins)));
    }

    private static final class Applied {
        private static final boolean CONFIRMED = confirm();

        private static boolean confirm() {
            var helpers = acoOwners(HELPER_MIXINS);
            if (pinnedCrazyTracker) helpers.add("mixins.crazyae2addons.json:resourcetracking.MixinCraftingCpuHelper");
            if (OrderedExecutionFeatures.craftingRequested() || Boolean.getBoolean("aco.measure.compiledProcessingExecution")) {
                return ScopedTransformOwners.matchesPhysical("appeng.crafting.execution.CraftingCpuHelper",
                                Set.of(ACO_CONFIG + FLOW), helpers)
                        && ScopedTransformOwners.matchesPhysical("appeng.crafting.inv.ListCraftingInventory",
                                Set.of(ACO_CONFIG + "ListCraftingInventoryExactCountsMixin"), acoOwners(INVENTORY_MIXINS))
                        && ScopedTransformOwners.matchesPhysical("appeng.api.stacks.KeyCounter",
                                Set.of(ACO_CONFIG + "KeyCounterEntryIterationMixin"), acoOwners(COUNTER_MIXINS));
            }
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
