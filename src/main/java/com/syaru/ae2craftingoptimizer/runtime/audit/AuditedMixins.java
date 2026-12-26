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
 * the DAG VM, or neutral only on a network of which a {@link PlanningTerm} holds ({@link PlanningVetoes}). A mixin is
 * taken as the one read only while it injects exactly what was read, injector by injector and target by target: an
 * update that changes or adds an injection, or targets another method, is read again before it passes, and until then
 * the calculation is AE2's (fail-closed).
 */
final class AuditedMixins {
    private static final String UTILITY = "com.lhy.ae2utility.mixin.";
    private static final String OVERWRITE = "Lorg/spongepowered/asm/mixin/Overwrite;";
    /**
     * Neutral for the plan: AE2 Lightning Tech times {@code run} for its report of AE2's own calculations; InsaneAE batches {@code CraftingTreeProcess.request} calls AE2 makes one craft at a time, to the same amounts, and
     * stands down while ACO owns exact calculation; AE2 Utility's act on a grid with an NBT tear card alone, whose
     * variants ACO's planner asks for itself ({@code compat.extendedae.TearCards}). InsaneAE 1.1.1 has the mixin in
     * another package: read there on its own, it injects the same and batches alike.
     */
    private static final Map<String, Set<String>> NEUTRAL = Map.of(
            "com.moakiee.ae2lt.mixin.CraftingCalculationReportMixin", Set.of("Inject:run"),
            "jp.main.taikun.insaneae.mixin.crafting.CraftingTreeNodeMixin",
            Set.of("Inject:request", "ModifyVariable:request", "Redirect:request"),
            "jp.main.taikun.insaneae.mixin.CraftingTreeNodeMixin",
            Set.of("Inject:request", "ModifyVariable:request", "Redirect:request"),
            UTILITY + "MixinCraftingCalculation", Set.of("Inject:<init>", "WrapMethod:run"),
            UTILITY + "MixinCraftingCalculationMissing", Set.of("Inject:addMissing"),
            UTILITY + "MixinCraftingTreeNode", Set.of("WrapMethod:getValidItemTemplates"),
            UTILITY + "MixinCraftingTreeProcess", Set.of("Inject:getOutputCount", "Redirect:request"));
    private static final Set<String> THUNDERBOLT_SERVICE = Set.of("Inject:beginCraftingCalculation",
            "Inject:onServerEndTick", "Inject:removeNode", "Inject:addNode", "Inject:updateCPUClusters",
            "Inject:submitJob", "Inject:getCpus", "Inject:getRequestedAmount", "Inject:hasCpu");
    /**
     * Neutral where its term holds:
     * <ul>
     *   <li>Thunderbolt 1 (its 1.20.1 v2 mixins) plans differently only for its own (time wheel) CPU clusters, which it
     *       enables in {@code beginCraftingCalculation}; with every CPU of the grid one ACO runs, the calculation is
     *       AE2's.</li>
     *   <li>Thunderbolt 2 (2.0.0-beta.2) hands the calculation, in {@code beginCraftingCalculation}, the engines chosen
     *       for the grid, whatever its CPUs; where that is AE2's calculation alone, its hooks only count and time it,
     *       and finish its plan as ACO then finishes its own ({@code compat.thunderbolt.ThunderboltPlans}).</li>
     *   <li>AE2 Patterns (ae2mrp 0.1.3) spreads what a composite pattern of the grid makes over its source patterns;
     *       with no such pattern on the grid it returns before it changes anything. With its planner policy registered it
     *       plans at HEAD what the policy cannot say, and ACO's planner spreads the rest as the policy says.</li>
     * </ul>
     */
    private static final Map<String, Conditional> CONDITIONAL = Map.of(
            "com.moakiee.thunderbolt.ae2.mixin.CraftingCalculationMixin",
            new Conditional(PlanningTerm.KNOWN_CPUS, Set.of("Inject:run", "Inject:runCraftAttempt")),
            "com.moakiee.thunderbolt.ae2.mixin.ExtendedCraftingCpuServiceMixin",
            new Conditional(PlanningTerm.KNOWN_CPUS, THUNDERBOLT_SERVICE),
            "com.moakiee.thunderbolt.mixin.ae2.crafting.CraftingCalculationMixin",
            new Conditional(PlanningTerm.THUNDERBOLT_STANDARD, Set.of("Inject:run", "WrapOperation:run",
                    "Inject:runCraftAttempt", "Inject:handlePausing")),
            "com.moakiee.thunderbolt.mixin.ae2.crafting.ExtendedCraftingCpuServiceMixin",
            new Conditional(PlanningTerm.THUNDERBOLT_STANDARD, THUNDERBOLT_SERVICE),
            "com.syaru.ae2mrp.mixin.CompositeCalculationMixin",
            new Conditional(PlanningTerm.NO_COMPOSITES, Set.of("Inject:computePlan")),
            "com.syaru.ae2mrp.mixin.CompositeNodeMixin",
            new Conditional(PlanningTerm.NO_COMPOSITES, Set.of("Redirect:request", "Inject:request")));

    private AuditedMixins() {
    }

    /** A mixin read and found neutral where {@code term} holds, while it injects exactly {@code read}. */
    private record Conditional(PlanningTerm term, Set<String> read) {
    }

    /** Whether the mixin {@code name} is the neutral one that was read. */
    static boolean neutral(String name, ClassNode node) {
        return matches(NEUTRAL.get(name), node);
    }

    /** What a network must be for the mixin {@code name} to be neutral, or null where it is none that was read. */
    static PlanningTerm term(String name, ClassNode node) {
        Conditional conditional = CONDITIONAL.get(name);
        return conditional != null && matches(conditional.read(), node) ? conditional.term() : null;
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
