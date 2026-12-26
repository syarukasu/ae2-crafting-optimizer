package com.syaru.ae2craftingoptimizer.runtime.audit;

import com.mojang.logging.LogUtils;
import java.util.List;
import java.util.Set;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;
import org.slf4j.Logger;

/**
 * Fail-closed gate of a normal order planned on the DAG VM ({@code NormalOrders}): the VM stands for AE2's
 * {@code CraftingCalculation} run; the plan is then built by AE2's own {@code CraftingSimulationState.buildCraftingPlan}
 * on a {@code CraftingCalculation} AE2's constructor made. So a mixin of another mod on the planning classes is
 * harmless where it only acts on what still runs (constructors, {@code buildCraftingPlan}, the getters it reads), and
 * on {@code CraftingService.beginCraftingCalculation} where it runs at HEAD, before the branch. Anything else the
 * branch would skip keeps AE2's own calculation, unless its source was read and found neutral for the plan and it
 * still injects exactly what was read ({@link AuditedMixins}); a mixin that is neutral on some networks only asks, at
 * every order, that the order's network is one of them ({@link PlanningTerm}).
 */
public final class PlanningVetoes {
    private static final Logger LOG = LogUtils.getLogger();
    private static final String SERVICE = "appeng.me.service.CraftingService";
    private static final String BEGIN = "beginCraftingCalculation";
    private static final String[] PLANNING = {"appeng.crafting.CraftingCalculation", "appeng.crafting.CraftingTreeNode",
        "appeng.crafting.CraftingTreeProcess", "appeng.crafting.inv.CraftingSimulationState",
        "appeng.crafting.inv.ChildCraftingSimulationState", "appeng.crafting.inv.NetworkCraftingSimulationState"};
    /**
     * What still runs on the branch: AE2's constructors, its plan builder and the getters the builder reads; and
     * {@code handlePausing}, which only yields the calculation's time slice and never changes a plan.
     */
    private static final Set<String> ON_PATH = Set.of("<init>", "buildCraftingPlan", "isSimulation", "getOutput",
            "getMissingItems", "hasMultiplePaths", "handlePausing");
    private PlanningVetoes() {
    }

    /** What all mixins together leave to ACO, read once after every mod's mixins were applied. */
    public static PlanningGate gate() {
        return Holder.GATE;
    }

    private static final class Holder {
        static final PlanningGate GATE = compute();
    }

    private static PlanningGate compute() {
        if (!ForeignMixins.serviceRunning()) {
            return PlanningGate.CLEAR;
        }
        PlanningGate gate = classGate(SERVICE, true);
        for (String name : PLANNING) {
            gate = gate.and(classGate(name, false));
        }
        return gate;
    }

    private static PlanningGate classGate(String className, boolean service) {
        PlanningGate gate = PlanningGate.CLEAR;
        for (AppliedMixins.Applied mixin : AppliedMixins.of(className)) {
            if (!ForeignMixins.own(mixin.name()) && !mixin.accessorOnly()) {
                gate = gate.and(mixinGate(mixin.name(), mixin.node(), service));
            }
        }
        return gate;
    }

    /** What the mixin {@code name} on the crafting service, or on a planning class, leaves to ACO. */
    static PlanningGate mixinGate(String name, ClassNode node, boolean service) {
        if (!skipped(node, service) || AuditedMixins.neutral(name, node)) {
            return PlanningGate.CLEAR;
        }
        PlanningTerm term = AuditedMixins.term(name, node);
        if (term == null) {
            LOG.info("ACO plans normal orders with AE2's calculation because of foreign mixin {}", name);
            return PlanningGate.VETOED;
        }
        LOG.info("ACO plans normal orders on the DAG VM only where {} holds because of foreign mixin {}", term, name);
        return PlanningGate.asking(term);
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

    /** Whether {@code desc} is an injector annotation (Mixin's or MixinExtras'). */
    static boolean injector(String desc) {
        return desc.startsWith("Lorg/spongepowered/asm/mixin/injection/")
                || desc.startsWith("Lcom/llamalad7/mixinextras/injector/");
    }
}
