package com.syaru.ae2craftingoptimizer.integration;

import com.syaru.ae2craftingoptimizer.config.ACOConfig;

/** Independent launch switches for measuring the crafting and storage replacements. */
public final class OrderedExecutionFeatures {
    private static final boolean BOTH = Boolean.getBoolean("aco.measure.orderedExecutionAndStorage");
    private static final boolean CRAFTING = BOTH || Boolean.getBoolean("aco.measure.orderedCrafting");
    private static final boolean STORAGE = BOTH || Boolean.getBoolean("aco.measure.orderedStorage");

    private OrderedExecutionFeatures() {}

    public static boolean craftingRequested() {
        return CRAFTING;
    }

    public static boolean storageRequested() {
        return STORAGE;
    }

    public static boolean crafting() {
        return CRAFTING && ACOConfig.nativeExecutionQueriesEnabled();
    }

    public static boolean storage() {
        return STORAGE && ACOConfig.isLoaded() && ACOConfig.enableExactBigIntegerInventorySnapshots();
    }
}
