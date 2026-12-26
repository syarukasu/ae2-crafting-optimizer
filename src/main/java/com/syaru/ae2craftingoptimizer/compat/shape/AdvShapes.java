package com.syaru.ae2craftingoptimizer.compat.shape;

import java.util.List;

/**
 * Structural checks of the AdvancedAE directional batch ({@code AdvDirectionalBatch}); see {@link ClassShape}. The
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
            ShapeChecks.Common.PROCESSING_PUSH, ShapeChecks.Common.DETAILS_PUSH);

    private AdvShapes() {
    }

    static List<ClassShape> of(String mixin) {
        return "AdvDirectionalBatchMixin".equals(mixin) ? DIRECTIONAL_BATCH : Cpu.of(mixin);
    }

    /**
     * Structural checks of the AdvancedAE quantum computer hooks ({@link ClassShape}): every member their mixins
     * shadow, access or inject into, on the CPU logic, the sub-CPU, the cluster, the core block entity and the
     * executing job, and on AE2's crafting service, where the quantum computer's ACO orders are reported as AdvancedAE
     * reports its sub-CPUs' jobs ({@code CraftingServiceQuantumWaitsMixin}). The eleven mixins apply together or not at
     * all ({@link CompatOptions}): with any member changed in another AdvancedAE (or AE2) build they all stay off, and
     * the quantum computer keeps AdvancedAE's own crafting, never half hooked and never a failed start. Audited against
     * AdvancedAE 1.3.5 and 1.3.6 (the same members).
     */
    static final class Cpu {
        /** The quantum computer's mixins, one group. */
        static final List<String> MIXINS = List.of("AdvCraftingBlockEntityBreakMixin", "AdvCraftingCpuClusterAccessor",
                "AdvCraftingCpuClusterUnifiedMixin", "AdvCraftingCpuLogicCancelMixin", "AdvCraftingCpuLogicFrontMixin",
                "AdvCraftingCpuLogicOwnerMixin", "AdvCraftingCpuLogicShownMixin", "AdvCraftingCpuLogicWaitingMixin",
                "AdvExecutingCraftingJobAccessor", "AdvTaskProgressAccessor", "CraftingServiceQuantumWaitsMixin");
        private static final String AAE = "net/pedroksl/advanced_ae/common/";
        private static final String LOGIC = AAE + "logic/AdvCraftingCPULogic";
        private static final String CPU = AAE + "cluster/AdvCraftingCPU";
        private static final String CLUSTER = AAE + "cluster/AdvCraftingCPUCluster";
        private static final String JOB = AAE + "logic/ExecutingCraftingJob";
        private static final String NBT = "(Lnet/minecraft/nbt/CompoundTag;)V";
        private static final String SERVICE = "appeng/me/service/CraftingService";

        /** The logic: its front (submit, tick, the status answers, saving), its cancel and its waiting report. */
        private static final ClassShape LOGIC_SHAPE = new ClassShape(LOGIC)
                .field("cpu", "L" + CPU + ";")
                .field("job", "L" + JOB + ";")
                .field("inventory", "Lappeng/crafting/inv/ListCraftingInventory;")
                .field("listeners", "Ljava/util/Set;")
                .field("lastModifiedOnTick", "J")
                .method("trySubmitJob", null)
                .method("tickCraftingLogic", null)
                .method("hasJob", "()Z")
                .method("getFinalJobOutput", null)
                .method("getElapsedTimeTracker", null)
                .method("getLastLink", null)
                .method("getStored", null)
                .method("getWaitingFor", null)
                .method("getPendingOutputs", null)
                .method("getAllItems", null)
                .method("getAllWaitingFor", null)
                .method("writeToNBT", NBT)
                .method("readFromNBT", NBT)
                .method("cancel", "()V")
                .method("postChange", null)
                .method("finishJob", "(Z)V")
                .method("executeCrafting", null)
                .method("insert", "(Lappeng/api/stacks/AEKey;JLappeng/api/config/Actionable;)J");
        private static final ClassShape CPU_SHAPE = new ClassShape(CPU)
                .field("cluster", "L" + CLUSTER + ";")
                .field("uniqueId", "Ljava/util/UUID;")
                .field("craftingLogic", "L" + LOGIC + ";");
        /** The cluster: its storage, state and sub-CPUs, the cancels and its saving. */
        private static final ClassShape CLUSTER_SHAPE = new ClassShape(CLUSTER)
                .field("remainingStorage", "J")
                .field("activeCpus", "Ljava/util/HashMap;")
                .method("isActive", "()Z")
                .method("isDestroyed", "()Z")
                .method("getGrid", "()Lappeng/api/networking/IGrid;")
                .method("getAvailableStorage", "()J")
                .method("getCoProcessors", "()I")
                .method("getSelectionMode", "()Lappeng/api/config/CpuSelectionMode;")
                .method("getLevel", "()Lnet/minecraft/world/level/Level;")
                .method("getSrc", "()Lappeng/api/networking/security/IActionSource;")
                .method("markDirty", "()V")
                .method("recalculateRemainingStorage", "()V")
                .method("cancelJobs", null)
                .method("cancelJob", null)
                .method("writeToNBT", NBT)
                .method("readFromNBT", NBT);
        private static final ClassShape CORE_SHAPE = new ClassShape(AAE + "entities/AdvCraftingBlockEntity")
                .field("cluster", "L" + CLUSTER + ";")
                .method("isCoreBlock", "()Z")
                .method("breakCluster", null);
        private static final ClassShape JOB_SHAPE = new ClassShape(JOB)
                .field("waitingFor", "Lappeng/crafting/inv/ListCraftingInventory;")
                .field("tasks", "Ljava/util/Map;")
                .field("remainingAmount", "J")
                .field("link", "Lappeng/crafting/CraftingLink;")
                .field("finalOutput", "Lappeng/api/stacks/GenericStack;")
                .field("playerId", "Ljava/lang/Integer;")
                .field("timeTracker", "L" + AAE + "logic/ElapsedTimeTracker;");
        private static final ClassShape PROGRESS_SHAPE = new ClassShape(JOB + "$TaskProgress").field("value", "J");
        /**
         * AE2's crafting service: its tick reads the last processed change, then recounts what is being crafted before
         * its watchers hear of it; its count of a key returns a long.
         */
        private static final ClassShape SERVICE_SHAPE = new ClassShape(SERVICE)
                .field("grid", "Lappeng/api/networking/IGrid;")
                .field("currentlyCrafting", "Ljava/util/Set;")
                .field("lastProcessedCraftingLogicChangeTick", "J")
                .field("interests", "Lcom/google/common/collect/Multimap;")
                .method("onServerEndTick", "()V",
                        Need.before(Need.reads(SERVICE, "lastProcessedCraftingLogicChangeTick"),
                        Need.reads(SERVICE, "interests")))
                .method("getRequestedAmount", "(Lappeng/api/stacks/AEKey;)J");
        private static final List<ClassShape> GROUP = List.of(LOGIC_SHAPE, CPU_SHAPE, CLUSTER_SHAPE, CORE_SHAPE,
                JOB_SHAPE, PROGRESS_SHAPE, SERVICE_SHAPE);

        private Cpu() {
        }

        /** The shapes of the whole group for any of its mixins, an empty list for any other mixin. */
        static List<ClassShape> of(String mixin) {
            return MIXINS.contains(mixin) ? GROUP : List.of();
        }
    }
}
