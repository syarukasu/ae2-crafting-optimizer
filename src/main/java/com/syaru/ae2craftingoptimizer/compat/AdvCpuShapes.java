package com.syaru.ae2craftingoptimizer.compat;

import java.util.List;

/**
 * Structural checks of the AdvancedAE quantum computer hooks ({@link ClassShape}): every member their mixins shadow,
 * access or inject into, on the CPU logic, the sub-CPU, the cluster, the core block entity and the executing job, and
 * on AE2's crafting service, where the quantum computer's ACO orders are reported as AdvancedAE reports its sub-CPUs'
 * jobs ({@code CraftingServiceQuantumWaitsMixin}). The eleven mixins apply together or not at all ({@link
 * CompatOptions}): with any member changed in another AdvancedAE (or AE2) build they all stay off, and the quantum
 * computer keeps AdvancedAE's own crafting, never half hooked and never a failed start. Audited against AdvancedAE
 * 1.3.5 and 1.3.6 (the same members).
 */
final class AdvCpuShapes {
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
            .method("onServerEndTick", "()V", Need.before(Need.reads(SERVICE, "lastProcessedCraftingLogicChangeTick"),
                    Need.reads(SERVICE, "interests")))
            .method("getRequestedAmount", "(Lappeng/api/stacks/AEKey;)J");
    private static final List<ClassShape> GROUP = List.of(LOGIC_SHAPE, CPU_SHAPE, CLUSTER_SHAPE, CORE_SHAPE, JOB_SHAPE,
            PROGRESS_SHAPE, SERVICE_SHAPE);

    private AdvCpuShapes() {
    }

    /** The shapes of the whole group for any of its mixins, an empty list for any other mixin. */
    static List<ClassShape> of(String mixin) {
        return MIXINS.contains(mixin) ? GROUP : List.of();
    }
}
