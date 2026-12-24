package com.syaru.ae2craftingoptimizer.runtime.audit;

import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * Other mods' mixins on AE2's planning classes whose source was read and found neutral for a normal order planned on
 * the DAG VM, or neutral only while every CPU is one ACO runs ({@link PlanningVetoes}). A mixin is taken as the one
 * read only while it injects exactly what was read, injector by injector and target by target: an update that changes
 * or adds an injection, or targets another method, is read again before it passes, and until then the calculation is
 * AE2's (fail-closed).
 */
final class AuditedMixins {
    private static final String UTILITY = "com.lhy.ae2utility.mixin.";
    private static final String OVERWRITE = "Lorg/spongepowered/asm/mixin/Overwrite;";
    /**
     * Neutral for the plan: AE2 Lightning Tech times {@code run} for its report of AE2's own calculations; InsaneAE batches {@code CraftingTreeProcess.request} calls AE2 makes one craft at a time, to the same amounts, and
     * stands down while ACO owns exact calculation; AE2 Utility's act on a grid with an NBT tear card alone, whose
     * variants ACO's planner asks for itself ({@code compat.extendedae.TearCards}).
     */
    private static final Map<String, Set<String>> NEUTRAL = Map.of(
            "com.moakiee.ae2lt.mixin.CraftingCalculationReportMixin", Set.of("Inject:run"),
            "jp.main.taikun.insaneae.mixin.crafting.CraftingTreeNodeMixin",
            Set.of("Inject:request", "ModifyVariable:request", "Redirect:request"),
            UTILITY + "MixinCraftingCalculation", Set.of("Inject:<init>", "WrapMethod:run"),
            UTILITY + "MixinCraftingCalculationMissing", Set.of("Inject:addMissing"),
            UTILITY + "MixinCraftingTreeNode", Set.of("WrapMethod:getValidItemTemplates"),
            UTILITY + "MixinCraftingTreeProcess", Set.of("Inject:getOutputCount", "Redirect:request"));
    /**
     * Plans differently only for Thunderbolt's own (time wheel) CPU clusters (its 1.20.1 v2 mixins), which it enables
     * in {@code beginCraftingCalculation}; with every CPU of the grid one ACO runs, the calculation is AE2's.
     */
    private static final Map<String, Set<String>> FOR_UNKNOWN_CPUS = Map.of(
            "com.moakiee.thunderbolt.ae2.mixin.CraftingCalculationMixin", Set.of("Inject:run", "Inject:runCraftAttempt"),
            "com.moakiee.thunderbolt.ae2.mixin.ExtendedCraftingCpuServiceMixin", Set.of("Inject:beginCraftingCalculation",
                    "Inject:onServerEndTick", "Inject:removeNode", "Inject:addNode", "Inject:updateCPUClusters",
                    "Inject:submitJob", "Inject:getCpus", "Inject:getRequestedAmount", "Inject:hasCpu"));

    private AuditedMixins() {
    }

    /** Whether the mixin {@code name} is the neutral one that was read. */
    static boolean neutral(String name, ClassNode node) {
        return matches(NEUTRAL.get(name), node);
    }

    /** Whether the mixin {@code name} is the one read that acts for CPUs ACO does not run only. */
    static boolean forUnknownCpus(String name, ClassNode node) {
        return matches(FOR_UNKNOWN_CPUS.get(name), node);
    }

    private static boolean matches(Set<String> read, ClassNode node) {
        return read != null && read.equals(injections(node));
    }

    /** Every injection of the mixin as {@code Injector:target} (an overwrite as {@code Overwrite:method}). */
    static Set<String> injections(ClassNode node) {
        ObjectOpenHashSet<String> found = new ObjectOpenHashSet<>();
        for (MethodNode method : node.methods) {
            collect(method, method.visibleAnnotations, found);
            collect(method, method.invisibleAnnotations, found);
        }
        return found;
    }

    private static void collect(MethodNode method, List<AnnotationNode> annotations, Set<String> found) {
        for (int i = 0; annotations != null && i < annotations.size(); i++) {
            add(method, annotations.get(i), found);
        }
    }

    private static void add(MethodNode method, AnnotationNode annotation, Set<String> found) {
        if (OVERWRITE.equals(annotation.desc)) {
            found.add("Overwrite:" + method.name);
            return;
        }
        if (PlanningVetoes.injector(annotation.desc)) {
            String kind = kind(annotation.desc);
            for (String target : MixinTargets.methods(annotation)) {
                found.add(kind + ":" + target);
            }
        }
    }

    /** The injector's simple name: {@code Lorg/.../Inject;} gives {@code Inject}. */
    private static String kind(String desc) {
        return desc.substring(desc.lastIndexOf('/') + 1, desc.length() - 1);
    }
}
