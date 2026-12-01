package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.optimization.OptimizationFeature;
import java.util.Map;
import java.util.Optional;

/**
 * MixinとIssue #129の機能契約を結ぶ明示台帳。
 *
 * <p>未登録Mixinは通常AE2へ影響し得る責務が監査されていないため、
 * {@link AcoMixinPlugin}がfail-closedで適用を拒否する。
 */
public final class MixinFeatureCatalog {
    private static final Map<String, OptimizationFeature> FEATURES = Map.ofEntries(
            entry("CraftingPatternExecutionRemainderMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("CraftingCpuHelperExecutionMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("CraftingCpuInputReadinessMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("NativeCraftingSlotExtractionMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("CraftingReadinessInventoryMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("AdvancedAeInputReadinessMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("KeyCounterEntryIterationMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("UnorderedCraftingCandidatesMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("CraftingCpuHelperEntryIterationMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("CrazyCraftingResultCpuOrderMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("ThunderboltSharedInputScanMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("ThunderboltToolInputMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("ThunderboltReturnItemKeyInvoker", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("PassiveSkillTreeSocketClassificationMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("PassiveSkillTreeSocketTagSnapshotMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("PassiveSkillTreeDurabilityBonusMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("PassiveSkillTreeDurabilityReductionMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("MekanismRegistrationCacheMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("OrderedBalmWitnessMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("OrderedModernDispatchMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("MekanismRegisteredTileRouteMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("MekanismRecipeBucketSearchMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("MekanismFaceSlotsMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("MekanismNativeSlotFaceMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("MekanismNativeSlotManagerMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("MekanismNativeSlotReceiverMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("MekanismNativeSlotProxyMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("ReceiptProviderMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("MekanismDirectProviderMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("AppMekProviderLookupMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("NativeCraftingProviderIndexMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("InfinityBusDeltaMixin", OptimizationFeature.EXACT_INVENTORY_SNAPSHOT),
            entry("ReceiptTargetFactoryMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("ReceiptTargetMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("ReceiptCompositeMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("ReceiptItemFacadeMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("SparseProviderInputCopyMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("SparseProviderRecordCopyMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("ProcessingInputLookupMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("IOBusFilterTypeMetadataMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("NativeBusFilterTypesMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("StackTransferContextFilterTypesMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("InterfacePlanStackReuseMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("PatternProviderLogicCountedTargetMixin", OptimizationFeature.COUNTED_PROCESSING_TRANSFER),
            entry("PatternProviderTargetQueryMixin", OptimizationFeature.COUNTED_PROCESSING_TRANSFER),
            entry("PatternProviderTargetQueryCacheMixin", OptimizationFeature.COUNTED_PROCESSING_TRANSFER),
            entry("PatternProviderLazyTargetMixin", OptimizationFeature.COUNTED_PROCESSING_TRANSFER),
            entry("PatternProviderInputIterationMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("PatternProviderInputTypeSetMixin", OptimizationFeature.COUNTED_PROCESSING_TRANSFER),
            entry("ProviderBlockApiLookupMixin", OptimizationFeature.COUNTED_PROCESSING_TRANSFER),
            entry("ProviderBlockEntityAbsenceMixin", OptimizationFeature.COUNTED_PROCESSING_TRANSFER),
            entry("ProviderLevelChunkLookupMixin", OptimizationFeature.COUNTED_PROCESSING_TRANSFER),
            entry("ProviderFullChunkCacheMixin", OptimizationFeature.COUNTED_PROCESSING_TRANSFER),
            entry("ForgeExternalStrategyCacheAccessor", OptimizationFeature.COUNTED_PROCESSING_TRANSFER),
            entry("KeyCounterExecutionIndexMixin", OptimizationFeature.COUNTED_PROCESSING_TRANSFER),
            entry("NativeProcessingPatternCountedMemoMixin", OptimizationFeature.COUNTED_PROCESSING_TRANSFER),
            entry("GridMachineLookupMixin", OptimizationFeature.COUNTED_PROCESSING_TRANSFER),
            entry("GTBufferItemTotalMixin", OptimizationFeature.COUNTED_PROCESSING_TRANSFER),
            entry("GTBufferFluidTotalMixin", OptimizationFeature.COUNTED_PROCESSING_TRANSFER),
            entry("CraftingCpuLogicCountedTransferMixin", OptimizationFeature.COUNTED_PROCESSING_TRANSFER),
            entry("CountedProviderListMixin", OptimizationFeature.COUNTED_PROCESSING_TRANSFER),
            entry("GTBufferCountedTargetMixin", OptimizationFeature.COUNTED_PROCESSING_TRANSFER),
            entry("GTBufferCountedSlotMixin", OptimizationFeature.COUNTED_PROCESSING_TRANSFER),
            entry("AbstractMonitorPartDisplaySaturationMixin", OptimizationFeature.EXACT_INVENTORY_SNAPSHOT),
            entry("AdvancedAePatternProviderIntentCaptureMixin", OptimizationFeature.RECIPE_INTENT_BRIDGE),
            entry("AdvancedAeCraftingCpuExecutionMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("AdvancedAeCraftingOutputTraceMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("ProviderBulkMembershipMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("FactorySessionProviderScanMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("InsaneAeBulkProviderScanMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("CompoundTagCopyMixin", OptimizationFeature.NATIVE_EXECUTION_QUERIES),
            entry("AdvancedAePatternProviderLogicTargetAccessMixin", OptimizationFeature.TRANSACTIONAL_BATCHING),
            entry("AdvancedAeDirectionalTargetCacheMixin", OptimizationFeature.COUNTED_PROCESSING_TRANSFER),
            entry("AdvancedAeReactionChamberRecipeCacheMixin", OptimizationFeature.ADDON_MACHINE_CACHE),
            entry("Ae2OverclockParallelRuntimeCacheMixin", OptimizationFeature.ADDON_MACHINE_CACHE),
            entry("Ae2OverclockRuntimeCacheMixin", OptimizationFeature.ADDON_MACHINE_CACHE),
            entry("CraftingCalculationDiagnosticsMixin", OptimizationFeature.CRAFTING_QUERY_MEMOIZATION),
            entry("CraftingCalculationCheckedMathMixin", OptimizationFeature.CHECKED_CRAFTING_ARITHMETIC),
            entry("CraftingCalculationMemoLifecycleMixin", OptimizationFeature.CRAFTING_QUERY_MEMOIZATION),
            entry("CraftingCpuHelperCalculationMemoMixin", OptimizationFeature.CRAFTING_QUERY_MEMOIZATION),
            entry("CraftingSimulationIngredientSearchMixin", OptimizationFeature.CRAFTING_QUERY_MEMOIZATION),
            entry("KeyCounterCalculationIndexMixin", OptimizationFeature.CRAFTING_QUERY_MEMOIZATION),
            entry("CraftingPatternTaggedValidationMixin", OptimizationFeature.CRAFTING_QUERY_MEMOIZATION),
            entry("Ae2BigCapacityPlanSubmissionMixin", OptimizationFeature.ATOMIC_BIG_CAPACITY_PLANS),
            entry("Ae2ExactCraftingLogicMixin", OptimizationFeature.EXACT_VECTOR_CRAFTING),
            entry("CraftAmountMenuLongAmountMixin", OptimizationFeature.LONG_ROOT_AMOUNTS),
            entry("CraftConfirmMenuLongAmountMixin", OptimizationFeature.LONG_ROOT_AMOUNTS),
            entry("CraftingPlanSummaryWidePlanMixin", OptimizationFeature.BIG_INTEGER_BACKEND),
            entry("CraftingCpuLogicExecutionBudgetMixin", OptimizationFeature.CRAFTING_EXECUTION_BUDGET),
            entry("CraftingCpuLogicBatchSourceReceiptMixin", OptimizationFeature.TRANSACTIONAL_BATCHING),
            entry("CraftingCpuClusterTransactionAccessMixin", OptimizationFeature.TRANSACTIONAL_BATCHING),
            entry("CraftingBlockEntityTransactionAccessMixin", OptimizationFeature.TRANSACTIONAL_BATCHING),
            entry("CraftingProviderRefreshCoalescingMixin", OptimizationFeature.PROVIDER_REFRESH_COALESCING),
            entry("CraftingServiceCalculationDeduplicationMixin", OptimizationFeature.ACTIVE_CALCULATION_DEDUPLICATION),
            entry("CraftingServiceInvalidationMixin", OptimizationFeature.PROVIDER_GENERATION_TRACKING),
            entry("CraftingTreeCalculationMemoMixin", OptimizationFeature.CRAFTING_QUERY_MEMOIZATION),
            entry("CraftingTreeNodeCheckedMathMixin", OptimizationFeature.CHECKED_CRAFTING_ARITHMETIC),
            entry("CraftingTreeProcessCheckedMathMixin", OptimizationFeature.CHECKED_CRAFTING_ARITHMETIC),
            entry("CraftingSimulationStateCheckedMathMixin", OptimizationFeature.CHECKED_CRAFTING_ARITHMETIC),
            entry("DelegatingMEInventoryAccessor", OptimizationFeature.EXACT_INVENTORY_SNAPSHOT),
            entry("CompositeStorageInventoryCacheMixin", OptimizationFeature.EXACT_INVENTORY_SNAPSHOT),
            entry("CompositeStoragePublicationMixin", OptimizationFeature.EXACT_INVENTORY_SNAPSHOT),
            entry("StorageBusPublicationMixin", OptimizationFeature.EXACT_INVENTORY_SNAPSHOT),
            entry("BasicCellInventoryCountsMixin", OptimizationFeature.EXACT_INVENTORY_SNAPSHOT),
            entry("ExternalFluidStorageSimulationMixin", OptimizationFeature.EXACT_INVENTORY_SNAPSHOT),
            entry("ExtendedAeAssemblerMatrixClusterCacheMixin", OptimizationFeature.ADDON_MACHINE_CACHE),
            entry("ExtendedAeAssemblerMatrixCrafterCacheMixin", OptimizationFeature.ADDON_MACHINE_CACHE),
            entry("ExtendedAeCircuitCutterRecipeCacheMixin", OptimizationFeature.CIRCUIT_CUTTER_RECIPE_CACHE),
            entry("ExtendedAePlusAssemblerMatrixBusyCaptureMixin", OptimizationFeature.ADDON_MACHINE_CACHE),
            entry("ExecutingCraftingJobTransactionAccessMixin", OptimizationFeature.TRANSACTIONAL_BATCHING),
            entry("GTCEuRecipeLogicIntentFastPathMixin", OptimizationFeature.RECIPE_INTENT_BRIDGE),
            entry("GTRecipeDbIntentViewMixin", OptimizationFeature.RECIPE_INTENT_BRIDGE),
            entry("MekanismItemLookupIntentMixin", OptimizationFeature.RECIPE_INTENT_BRIDGE),
            entry("MegaCellsForgePlatformContextMixin", OptimizationFeature.MEGACELLS_CONTEXT_COMPATIBILITY),
            entry("KeyCounterBigIntegerSidecarLifecycleMixin", OptimizationFeature.EXACT_INVENTORY_SNAPSHOT),
            entry("ListCraftingInventoryExactCountsMixin", OptimizationFeature.EXACT_INVENTORY_SNAPSHOT),
            entry("MEStorageMenuDisplaySaturationMixin", OptimizationFeature.EXACT_INVENTORY_SNAPSHOT),
            entry("NetworkCraftingSimulationStateAccessor", OptimizationFeature.EXACT_INVENTORY_SNAPSHOT),
            entry("NetworkStorageCraftingPlanGenerationMixin", OptimizationFeature.PLANNING_REVISION_TRACKING),
            entry("NetworkStorageMountsAccessor", OptimizationFeature.EXACT_INVENTORY_SNAPSHOT),
            entry("PatternProviderLogicIntentCaptureMixin", OptimizationFeature.RECIPE_INTENT_BRIDGE),
            entry("PatternProviderLogicTargetAccessMixin", OptimizationFeature.TRANSACTIONAL_BATCHING),
            entry("StorageServiceCraftingPlanGenerationMixin", OptimizationFeature.PLANNING_REVISION_TRACKING),
            entry("StorageServiceWatcherHistoryMixin", OptimizationFeature.EXACT_INVENTORY_SNAPSHOT),
            entry("StorageServiceLevelEmitterContinuationMixin", OptimizationFeature.EXACT_INVENTORY_SNAPSHOT),
            entry("LevelEmitterTraceStorageMixin", OptimizationFeature.EXACT_INVENTORY_SNAPSHOT),
            entry("LevelEmitterTraceOwnerMixin", OptimizationFeature.EXACT_INVENTORY_SNAPSHOT),
            entry("LevelEmitterTracePlatformMixin", OptimizationFeature.EXACT_INVENTORY_SNAPSHOT),
            entry("LevelEmitterTraceBlockUpdateMixin", OptimizationFeature.EXACT_INVENTORY_SNAPSHOT),
            entry("TaskProgressTransactionAccessMixin", OptimizationFeature.TRANSACTIONAL_BATCHING),
            entry("ExtendedAePlusBigIntegerCellInventoryAccessor", OptimizationFeature.EXACT_INVENTORY_SNAPSHOT),
            entry("ExtendedAePlusBigIntegerCellConsistencyMixin", OptimizationFeature.EXACT_INVENTORY_SNAPSHOT),
            entry("ExtendedAePlusBigIntegerCellListingMixin", OptimizationFeature.EXACT_INVENTORY_SNAPSHOT),
            entry("L2StorageEnchantmentIdMixin", OptimizationFeature.EXACT_INVENTORY_SNAPSHOT),
            entry("FilteredStorageGroupMergeMixin", OptimizationFeature.EXACT_INVENTORY_SNAPSHOT),
            entry("ExtendedAePlusInfinityStockOwnerMixin", OptimizationFeature.EXACT_INVENTORY_SNAPSHOT),
            entry("DiskCellMixin", OptimizationFeature.EXACT_INVENTORY_SNAPSHOT),
            entry("RadioactiveStockMixin", OptimizationFeature.EXACT_INVENTORY_SNAPSHOT),
            entry("CrazyAe2TrackingStockDelegateAccessor", OptimizationFeature.EXACT_INVENTORY_SNAPSHOT),
            entry("NativeKeyCounterStockMixin", OptimizationFeature.EXACT_INVENTORY_SNAPSHOT),
            entry("NativeVariantCounterStockMixin", OptimizationFeature.EXACT_INVENTORY_SNAPSHOT),
            entry("ExtendedAePlusInfinityDataStorageConsistencyMixin", OptimizationFeature.EXACT_INVENTORY_SNAPSHOT),
            entry("CraftAmountScreenLongAmountMixin", OptimizationFeature.LONG_ROOT_AMOUNTS),
            entry("NumberEntryWidgetExactCraftAmountMixin", OptimizationFeature.LONG_ROOT_AMOUNTS),
            entry("CraftConfirmScreenBigIntegerMixin", OptimizationFeature.BIG_INTEGER_BACKEND),
            entry("AEBaseScreenCraftingTitleMixin", OptimizationFeature.BIG_INTEGER_BACKEND),
            entry("CraftConfirmTableRendererBigIntegerMixin", OptimizationFeature.BIG_INTEGER_BACKEND),
            entry("NumberEntryWidgetAccessor", OptimizationFeature.LONG_ROOT_AMOUNTS));

    private MixinFeatureCatalog() {
    }

    public static Optional<OptimizationFeature> featureFor(String simpleMixinName) {
        return Optional.ofNullable(FEATURES.get(simpleMixinName));
    }

    public static boolean contains(String simpleMixinName) {
        return FEATURES.containsKey(simpleMixinName);
    }

    public static Map<String, OptimizationFeature> snapshot() {
        return Map.copyOf(FEATURES);
    }

    private static Map.Entry<String, OptimizationFeature> entry(
            String mixinName,
            OptimizationFeature feature) {
        return Map.entry(mixinName, feature);
    }
}
