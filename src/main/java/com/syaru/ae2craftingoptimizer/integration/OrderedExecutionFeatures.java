package com.syaru.ae2craftingoptimizer.integration;

import com.syaru.ae2craftingoptimizer.config.ACOConfig;

/** Independent launch switches for measuring the crafting and storage replacements. */
public final class OrderedExecutionFeatures {
    private static final boolean BOTH = Boolean.getBoolean("aco.measure.orderedExecutionAndStorage");
    private static final boolean CRAFTING = BOTH || Boolean.getBoolean("aco.measure.orderedCrafting");
    private static final boolean STORAGE = BOTH || Boolean.getBoolean("aco.measure.orderedStorage");
    private static final boolean DIRECT_PROVIDER = Boolean.getBoolean("aco.measure.directPushRouter");
    private static final boolean SHARED_PROVIDER = BOTH
            && Boolean.parseBoolean(System.getProperty("aco.measure.sharedRuntimeDelivery", "true"));
    /** Non-native GT buffer candidates, provider cycle and bulk extraction stay behind their own opt-in. */
    private static final boolean GT_BUFFER_BATCH = Boolean.getBoolean("aco.measure.thunderboltGtBufferBatch");
    private static final boolean ADVANCED_CPU_ORDINARY_FIRST = Boolean.getBoolean("aco.measure.advancedCpuOrdinaryFirst");
    private static final boolean ADVANCED_CPU_EMPTY_BATCH_CYCLE =
            ADVANCED_CPU_ORDINARY_FIRST && Boolean.getBoolean("aco.measure.advancedCpuEmptyBatchCycle");
    private static final boolean ADVANCED_CPU_COUNTED_WAVES =
            Boolean.getBoolean("aco.measure.advancedCpuCountedWaves");

    private OrderedExecutionFeatures() {}

    public static boolean craftingRequested() {
        return CRAFTING;
    }

    public static boolean storageRequested() {
        return STORAGE;
    }

    public static boolean boundProviderRequested() {
        return SHARED_PROVIDER || DIRECT_PROVIDER;
    }

    public static boolean boundProviderSharesExecution() {
        return SHARED_PROVIDER;
    }

    public static boolean gtBufferBatchRequested() {
        return GT_BUFFER_BATCH;
    }

    public static boolean advancedCpuOrdinaryFirstRequested() {
        return ADVANCED_CPU_ORDINARY_FIRST;
    }

    public static boolean advancedCpuEmptyBatchCycleRequested() {
        return ADVANCED_CPU_EMPTY_BATCH_CYCLE;
    }

    /** Existing counted delivery can coexist with the ordinary provider router. */
    public static boolean advancedCpuCountedWavesRequested() {
        return CRAFTING || ADVANCED_CPU_COUNTED_WAVES;
    }

    public static boolean advancedCpuCountedWaves() {
        return advancedCpuCountedWavesRequested() && ACOConfig.nativeExecutionQueriesEnabled();
    }

    public static boolean crafting() {
        return CRAFTING && ACOConfig.nativeExecutionQueriesEnabled();
    }

    public static boolean storage() {
        return STORAGE && ACOConfig.isLoaded() && ACOConfig.enableExactBigIntegerInventorySnapshots();
    }
}
