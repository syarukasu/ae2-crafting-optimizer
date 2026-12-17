package com.syaru.ae2craftingoptimizer.compat;

import java.util.List;

/**
 * Audited members of the AdvancedAE directional batch ({@link AdvDirectionalBatch}), on the production (SRG)
 * jars: AdvancedAE 1.3.5 (its provider's push, target cache and directional pattern) and AE2 15.4.10 (the
 * processing pattern's input push). Any other bytes, a missing class or a deobfuscated build fail closed.
 */
final class AdvChecks {
    private static final String LOGIC = "net/pedroksl/advanced_ae/common/logic/";
    static final List<CompatSlice> DIRECTIONAL = List.of(
            new CompatSlice(LOGIC + "AdvPatternProviderLogic",
                    "pushPattern pushInputsDirectionally findAdapter adapterAcceptsItem adapterAcceptsAll rearrangeRoundRobin "
                            + "onPushPatternSuccess resetCraftingLock addToSendList sendStacksOut isBusy getActiveSides "
                            + "isBlocking getCraftingLockedReason getAvailablePatterns lambda$pushInputsDirectionally$* "
                            + "lambda$pushPattern$* lambda$addToSendList$* host mainNode sendList sendDirection directionMap "
                            + "roundRobinIndex targetCaches patterns",
                    "cc1aae9c50d23511e67674099512b6ee198131998d86db789278c7b7df1ce013"),
            // Its configured lock (LOCK_CRAFTING_MODE), read for the batch gate; a slice of its own keeps the one above.
            new CompatSlice(LOGIC + "AdvPatternProviderLogic", "getConfigManager", "2141d06ab1991b3d6bc6413356e992be7c7ef94cc11a6206dbfafc69a8dabbe1"),
            new CompatSlice(LOGIC + "AdvPatternProviderTargetCache", "<init> find wrapMeStorage", "7f7fade858f6a3f05046ab5ad8c7ccae57800c172dcf0fed4a768931e076e78e"),
            new CompatSlice(LOGIC + "AdvPatternProviderTargetCache$1", "<init> insert containsPatternInput", "c3ef2106d899cfc6a54f985feba8ca2d60e641de72481a7be64e1305547a5205"),
            new CompatSlice("net/pedroksl/advanced_ae/common/patterns/AdvProcessingPattern",
                    "directionalInputsSet getDirectionSideForInputKey getDirectionMap pushInputsToExternalInventory dirMap",
                    "ed8fe84a73348f3fab5ca07fb8def91c0817be012eb44a66737638e06b6d37ba"),
            new CompatSlice("appeng/crafting/pattern/AEProcessingPattern",
                    "pushInputsToExternalInventory supportsPushInputsToExternalInventory getInputs", "350ba209e7575a20bb5d0abe10d156ab7bc9b7f662e9da5aa2cb3db75a115f84"),
            new CompatSlice("appeng/api/crafting/IPatternDetails",
                    "pushInputsToExternalInventory supportsPushInputsToExternalInventory", "d030c05db36de4a73145fc4c3a8f570edbd6742486eccb6eeacaffe218b5cde3"));

    private AdvChecks() {
    }
}
