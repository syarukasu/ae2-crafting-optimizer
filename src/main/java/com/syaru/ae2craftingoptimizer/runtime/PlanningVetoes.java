package com.syaru.ae2craftingoptimizer.runtime;

import com.mojang.logging.LogUtils;
import java.util.List;
import java.util.Set;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Mixins;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/**
 * Fail-closed gate of a normal order planned on the DAG VM ({@code NormalOrders}): the VM stands for AE2's
 * {@code CraftingCalculation} run; the plan is then built by AE2's own {@code CraftingSimulationState.buildCraftingPlan}
 * on a {@code CraftingCalculation} AE2's constructor made. So a mixin of another mod on the planning classes is
 * harmless where it only acts on what still runs (constructors, {@code buildCraftingPlan}, the getters it reads), and
 * on {@code CraftingService.beginCraftingCalculation} where it runs at HEAD, before the branch. Anything else the
 * branch would skip keeps AE2's own calculation, unless its source was read and found neutral for the plan (listed
 * below); a mixin that only acts for CPU clusters ACO does not run asks every CPU of the grid to be one ACO knows.
 */
public final class PlanningVetoes {
    /** Nothing the branch skips is changed by another mod. */
    public static final int CLEAR = 0;
    /** Only audited mixins that act for CPU clusters ACO does not know: every CPU of the grid must be known. */
    public static final int KNOWN_CPUS = 1;
    /** A mixin of another mod changes what the branch would skip: AE2's own calculation. */
    public static final int VETOED = 2;
    private static final Logger LOG = LogUtils.getLogger();
    private static final String OWN = "com.syaru.ae2craftingoptimizer.";
    private static final String SERVICE = "appeng.me.service.CraftingService";
    private static final String BEGIN = "beginCraftingCalculation";
    private static final String[] PLANNING = {"appeng.crafting.CraftingCalculation", "appeng.crafting.CraftingTreeNode",
        "appeng.crafting.CraftingTreeProcess", "appeng.crafting.inv.CraftingSimulationState",
        "appeng.crafting.inv.ChildCraftingSimulationState", "appeng.crafting.inv.NetworkCraftingSimulationState"};
    /** What still runs on the branch: AE2's constructors, its plan builder and the getters the builder reads. */
    private static final Set<String> ON_PATH = Set.of("<init>", "buildCraftingPlan", "isSimulation", "getOutput",
            "getMissingItems", "hasMultiplePaths");
    /**
     * Read and found neutral for the plan: ExtendedAE Plus only changes how often {@code handlePausing} yields (time
     * slices); InsaneAE batches {@code CraftingTreeProcess.request} calls AE2 makes one craft at a time, to the same
     * amounts, and stands down while ACO owns exact calculation.
     */
    private static final Set<String> NEUTRAL = Set.of("com.extendedae_plus.mixin.ae2.CraftingCalculationMixin",
            "jp.main.taikun.insaneae.mixin.crafting.CraftingTreeNodeMixin");
    /**
     * Read and found to plan differently only for Thunderbolt's own (time wheel) CPU clusters, which it enables in
     * {@code beginCraftingCalculation}; with every CPU of the grid one ACO runs, the calculation is AE2's.
     */
    private static final Set<String> FOR_UNKNOWN_CPUS = Set.of("com.moakiee.thunderbolt.ae2.mixin.CraftingCalculationMixin",
            "com.moakiee.thunderbolt.ae2.mixin.ExtendedCraftingCpuServiceMixin");

    private PlanningVetoes() {
    }

    /** {@link #CLEAR}, {@link #KNOWN_CPUS} or {@link #VETOED}, read once after every mod's mixins were applied. */
    public static int verdict() {
        return Holder.VERDICT;
    }

    private static final class Holder {
        static final int VERDICT = compute();
    }

    private static int compute() {
        if (!ForeignMixins.serviceRunning()) {
            return CLEAR;
        }
        int verdict = classVerdict(SERVICE, true);
        for (String name : PLANNING) {
            verdict = Math.max(verdict, classVerdict(name, false));
        }
        return verdict;
    }

    private static int classVerdict(String className, boolean service) {
        int verdict = CLEAR;
        for (IMixinInfo info : Mixins.getMixinsForClass(className)) {
            if (!info.getClassName().startsWith(OWN) && !ForeignMixins.accessorOnly(info)) {
                verdict = Math.max(verdict, mixinVerdict(info, service));
            }
        }
        return verdict;
    }

    private static int mixinVerdict(IMixinInfo info, boolean service) {
        String name = info.getClassName();
        if (!skipped(info.getClassNode(0), service) || NEUTRAL.contains(name)) {
            return CLEAR;
        }
        int verdict = FOR_UNKNOWN_CPUS.contains(name) ? KNOWN_CPUS : VETOED;
        LOG.info("ACO plans normal orders {} because of foreign mixin {}",
                verdict == VETOED ? "with AE2's calculation" : "on the DAG VM only with known CPUs", name);
        return verdict;
    }

    /** Whether the mixin changes a method the branch skips. */
    private static boolean skipped(ClassNode node, boolean service) {
        for (MethodNode method : node.methods) {
            if (anySkips(method, method.visibleAnnotations, service) || anySkips(method, method.invisibleAnnotations, service)) {
                return true;
            }
        }
        return false;
    }

    private static boolean anySkips(MethodNode method, List<AnnotationNode> annotations, boolean service) {
        if (annotations == null) {
            return false;
        }
        for (AnnotationNode annotation : annotations) {
            if (skips(method, annotation, service)) {
                return true;
            }
        }
        return false;
    }

    /** Whether an overwrite, or an injector into a method, of the mixin changes what the branch skips. */
    private static boolean skips(MethodNode method, AnnotationNode annotation, boolean service) {
        if ("Lorg/spongepowered/asm/mixin/Overwrite;".equals(annotation.desc)) {
            return skipsTarget(method.name, service, false);
        }
        if (!injector(annotation.desc)) {
            return false;
        }
        for (String target : MixinTargets.methods(annotation)) {
            if (skipsTarget(target, service, MixinTargets.atHead(annotation))) {
                return true;
            }
        }
        return false;
    }

    /** The service's method is skipped after HEAD; a planning class' method off the path is skipped whole. */
    private static boolean skipsTarget(String target, boolean service, boolean atHead) {
        return service ? BEGIN.equals(target) && !atHead : !ON_PATH.contains(target);
    }

    private static boolean injector(String desc) {
        return desc.startsWith("Lorg/spongepowered/asm/mixin/injection/")
                || desc.startsWith("Lcom/llamalad7/mixinextras/injector/");
    }
}
