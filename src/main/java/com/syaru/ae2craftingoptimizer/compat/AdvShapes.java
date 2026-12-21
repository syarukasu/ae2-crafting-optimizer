package com.syaru.ae2craftingoptimizer.compat;

import java.util.List;

/**
 * Structural checks of the AdvancedAE directional batch ({@link AdvDirectionalBatch}); see {@link ClassShape}. The
 * batch reproduces the provider's {@code pushPattern} and {@code pushInputsDirectionally}: the gate (empty send
 * list, active node, listed pattern, no lock, not blocking), the round robin over the active sides' targets, each
 * key into the face its pattern names or, for a pattern without directions, every key into the target's default face
 * once the target accepts some of each ({@code adapterAcceptsAll}), a remainder queued on the send list, and the state after the push (send
 * side, direction map, {@code sendStacksOut}, the round robin index). Audited against AdvancedAE 1.3.5 with AE2
 * 15.4.10, 15.4.12 and AE2-UELM 15.5.0.
 */
final class AdvShapes {
    private static final String LOGIC = "net/pedroksl/advanced_ae/common/logic/";
    private static final String PROVIDER = LOGIC + "AdvPatternProviderLogic";
    private static final String CACHE = LOGIC + "AdvPatternProviderTargetCache";
    private static final String DETAILS = "net/pedroksl/advanced_ae/common/patterns/AdvPatternDetails";
    private static final String PATTERN = "net/pedroksl/advanced_ae/common/patterns/AdvProcessingPattern";
    private static final String TARGET = "appeng/helpers/patternprovider/PatternProviderTarget";
    private static final String DIRECTION = "Lnet/minecraft/core/Direction;";
    private static final String KEYS = "[Lappeng/api/stacks/KeyCounter;";
    private static final String TO_TARGET = ")L" + TARGET + ";";
    private static final String SIDE_FACE = "(" + DIRECTION + DIRECTION + TO_TARGET;
    private static final String SIDE = "(" + DIRECTION + TO_TARGET;
    private static final String DIRECTIONALLY = "(" + DIRECTION + KEYS + "L" + DETAILS + ";)Z";
    private static final String QUEUE = "(Lappeng/api/stacks/AEKey;J)V";
    private static final Need PUSHED = Need.calls(PROVIDER, "onPushPatternSuccess", null);
    private static final Need SENT = Need.calls(PROVIDER, "sendStacksOut", "()Z");
    private static final Need ROTATED = Need.writes(PROVIDER, "roundRobinIndex");
    private static final Need SIDED = Need.writes(PROVIDER, "sendDirection");
    private static final Need MAPPED = Need.writes(PROVIDER, "directionMap");

    private static final ClassShape LOGIC_SHAPE = new ClassShape(PROVIDER)
            .field("host", "L" + LOGIC + "AdvPatternProviderLogicHost;")
            .field("mainNode", "Lappeng/api/networking/IManagedGridNode;")
            .field("sendList", "Ljava/util/List;")
            .field("sendDirection", DIRECTION)
            .field("directionMap", "Ljava/util/HashMap;")
            .field("roundRobinIndex", "I")
            .field("targetCaches", "[L" + CACHE + ";")
            .field("patterns", "Ljava/util/List;")
            .method("pushPattern", "(Lappeng/api/crafting/IPatternDetails;" + KEYS + ")Z",
                    Need.reads(PROVIDER, "sendList"), Need.calls(null, "isActive", "()Z"), Need.reads(PROVIDER, "patterns"),
                    Need.calls(PROVIDER, "getCraftingLockedReason", null), Need.calls(PROVIDER, "getActiveSides", null),
                    Need.calls(null, "acceptsPlans", "()Z"), Need.calls(PROVIDER, "findAdapter", SIDE),
                    Need.calls(PROVIDER, "rearrangeRoundRobin", null), Need.calls(PROVIDER, "isBlocking", "()Z"),
                    Need.calls(DETAILS, "directionalInputsSet", "()Z"),
                    Need.calls(PROVIDER, "pushInputsDirectionally", DIRECTIONALLY),
                    Need.calls("appeng/api/crafting/IPatternDetails", "supportsPushInputsToExternalInventory", "()Z"),
                    Need.calls(PROVIDER, "adapterAcceptsAll", null),
                    Need.calls("appeng/api/crafting/IPatternDetails", "pushInputsToExternalInventory", null),
                    PUSHED, SIDED, MAPPED, SENT, ROTATED)
            .method("pushInputsDirectionally", DIRECTIONALLY,
                    Need.calls(DETAILS, "getDirectionSideForInputKey", null),
                    Need.calls(PROVIDER, "findAdapter", SIDE_FACE), Need.calls(PROVIDER, "adapterAcceptsItem", null),
                    Need.calls(DETAILS, "pushInputsToExternalInventory", null), PUSHED, SIDED,
                    Need.calls(DETAILS, "getDirectionMap", null), MAPPED, SENT, ROTATED)
            .any("inserts a directional input or queues the rest", Need.calls(TARGET, "insert", null),
                    Need.calls(PROVIDER, "addToSendList", QUEUE))
            .method("findAdapter", SIDE, Need.calls(PROVIDER, "findAdapter", SIDE_FACE))
            .method("findAdapter", SIDE_FACE, Need.reads(PROVIDER, "targetCaches"), Need.calls(CACHE, "find", null))
            .method("adapterAcceptsItem", "(L" + TARGET + ";Lappeng/api/stacks/KeyCounter;)Z")
            .method("adapterAcceptsAll", "(L" + TARGET + ";" + KEYS + ")Z")
            .method("rearrangeRoundRobin", "(Ljava/util/List;)V", Need.reads(PROVIDER, "roundRobinIndex"))
            .method("onPushPatternSuccess", "(Lappeng/api/crafting/IPatternDetails;)V")
            .method("addToSendList", QUEUE, Need.reads(PROVIDER, "sendList"), Need.calls("java/util/List", "add", null))
            .method("sendStacksOut", "()Z", Need.reads(PROVIDER, "sendList"), Need.reads(PROVIDER, "directionMap"),
                    Need.calls(TARGET, "insert", null))
            .method("isBusy", "()Z", Need.reads(PROVIDER, "sendList"))
            .method("getActiveSides", "()Ljava/util/Set;")
            .method("isBlocking", "()Z")
            .method("getCraftingLockedReason", "()Lappeng/api/config/LockCraftingMode;")
            .method("getConfigManager", "()Lappeng/api/util/IConfigManager;")
            .method("getAvailablePatterns", "()Ljava/util/List;", Need.reads(PROVIDER, "patterns"));
    /** A side's targets: the block's own, or an ME storage wrapped to insert through it. */
    private static final ClassShape TARGET_CACHE = new ClassShape(CACHE)
            .method("find", SIDE, Need.calls(CACHE, "wrapMeStorage", null))
            .method("wrapMeStorage", "(Lappeng/api/storage/MEStorage;" + TO_TARGET, Need.creates(CACHE + "$1"));
    private static final ClassShape WRAPPED = new ClassShape(CACHE + "$1")
            .method("insert", "(Lappeng/api/stacks/AEKey;JLappeng/api/config/Actionable;)J",
                    Need.calls("appeng/api/storage/MEStorage", "insert", null))
            .method("containsPatternInput", "(Ljava/util/Set;)Z");
    /** The face of each input key, from the pattern's own direction map. */
    private static final ClassShape DIRECTIONAL = new ClassShape(PATTERN)
            .field("dirMap", "Ljava/util/LinkedHashMap;")
            .method("directionalInputsSet", "()Z", Need.reads(PATTERN, "dirMap"))
            .method("getDirectionSideForInputKey", "(Lappeng/api/stacks/AEKey;)" + DIRECTION,
                    Need.reads(PATTERN, "dirMap"))
            .method("getDirectionMap", "()Ljava/util/LinkedHashMap;", Need.reads(PATTERN, "dirMap"))
            .method("pushInputsToExternalInventory", "(" + KEYS + "Lappeng/api/crafting/IPatternDetails$PatternInputSink;)V",
                    Need.calls("appeng/crafting/pattern/AEProcessingPattern", "pushInputsToExternalInventory", null));
    private static final List<ClassShape> DIRECTIONAL_BATCH = List.of(LOGIC_SHAPE, TARGET_CACHE, WRAPPED, DIRECTIONAL,
            AeShapes.PROCESSING_PUSH, AeShapes.DETAILS_PUSH);

    private AdvShapes() {
    }

    static List<ClassShape> of(String mixin) {
        return "AdvDirectionalBatchMixin".equals(mixin) ? DIRECTIONAL_BATCH : AdvCpuShapes.of(mixin);
    }
}
