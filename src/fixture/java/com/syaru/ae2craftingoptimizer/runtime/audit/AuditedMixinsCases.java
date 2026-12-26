package com.syaru.ae2craftingoptimizer.runtime.audit;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * The audited foreign planning mixins ({@link AuditedMixins}) pass only as read: the same injectors on the same
 * targets. An added injection, another target or another injector kind makes the class unknown (fail-closed). Those that
 * are neutral on some networks only ask for them, all at once where several are there ({@link PlanningGate}). Jars in
 * {@code libs/} that hold one of them are checked as they are.
 */
public final class AuditedMixinsCases {
    private static final String INJECT = "Lorg/spongepowered/asm/mixin/injection/Inject;";
    private static final String REDIRECT = "Lorg/spongepowered/asm/mixin/injection/Redirect;";
    private static final String MODIFY_VARIABLE = "Lorg/spongepowered/asm/mixin/injection/ModifyVariable;";
    private static final String MODIFY_EXPRESSION = "Lcom/llamalad7/mixinextras/injector/ModifyExpressionValue;";
    private static final String REPORT = "com.moakiee.ae2lt.mixin.CraftingCalculationReportMixin";
    private static final String WRAP_OPERATION = "Lcom/llamalad7/mixinextras/injector/wrapoperation/WrapOperation;";
    private static final String INSANE = "jp.main.taikun.insaneae.mixin.crafting.CraftingTreeNodeMixin";
    private static final String INSANE_MOVED = "jp.main.taikun.insaneae.mixin.CraftingTreeNodeMixin";
    private static final String THUNDERBOLT = "com.moakiee.thunderbolt.ae2.mixin.CraftingCalculationMixin";
    private static final String THUNDERBOLT_2 = "com.moakiee.thunderbolt.mixin.ae2.crafting.CraftingCalculationMixin";
    private static final String THUNDERBOLT_2_SERVICE =
            "com.moakiee.thunderbolt.mixin.ae2.crafting.ExtendedCraftingCpuServiceMixin";
    private static final String COMPOSITE = "com.syaru.ae2mrp.mixin.CompositeCalculationMixin";
    private static final String COMPOSITE_NODE = "com.syaru.ae2mrp.mixin.CompositeNodeMixin";

    private AuditedMixinsCases() {
    }

    public static void run() throws IOException {
        neutral();
        conditional();
        gates();
        packJars();
        System.out.println("  audited planning mixins pass only as read");
    }

    private static void neutral() {
        check(AuditedMixins.neutral(REPORT, mixin(method(INJECT, "run"))), "AE2 Lightning Tech's report timer is neutral");
        check(!AuditedMixins.neutral(REPORT, mixin(method(INJECT, "run"), method(INJECT, "computePlan"))),
                "an added injection makes it unknown");
        check(!AuditedMixins.neutral(REPORT, mixin(method(REDIRECT, "run"))), "another injector kind makes it unknown");
        for (String insane : List.of(INSANE, INSANE_MOVED)) {
            check(AuditedMixins.neutral(insane, mixin(method(INJECT, "request"), method(MODIFY_VARIABLE, "request"),
                    method(REDIRECT, "request"))), "InsaneAE as read is neutral: " + insane);
            check(!AuditedMixins.neutral(insane, mixin(method(INJECT, "request"), method(REDIRECT, "request"))),
                    "an InsaneAE without one of its injections is not the one read: " + insane);
            check(!AuditedMixins.neutral(insane, mixin(method(INJECT, "request"), method(MODIFY_VARIABLE, "request"),
                    method(REDIRECT, "request"), method(INJECT, "buildChildPatterns"))),
                    "an InsaneAE that injects more is not the one read: " + insane);
        }
        check(!AuditedMixins.neutral("other.Mixin", mixin(method(MODIFY_EXPRESSION, "run"))),
                "a class never read is never neutral, whatever it injects");
    }

    /** Each mixin that is neutral on some networks only, as read, with an injection less, and with one more. */
    private static void conditional() {
        conditional(THUNDERBOLT, PlanningTerm.KNOWN_CPUS, method(INJECT, "run"), method(INJECT, "runCraftAttempt"));
        conditional(THUNDERBOLT_2, PlanningTerm.THUNDERBOLT_STANDARD, method(INJECT, "run"), method(WRAP_OPERATION, "run"),
                method(INJECT, "runCraftAttempt"), method(INJECT, "handlePausing"));
        conditional(COMPOSITE, PlanningTerm.NO_COMPOSITES, method(INJECT, "computePlan"));
        conditional(COMPOSITE_NODE, PlanningTerm.NO_COMPOSITES, method(REDIRECT, "request"), method(INJECT, "request"));
        check(AuditedMixins.term(THUNDERBOLT_2, mixin(method(INJECT, "run"), method(INJECT, "runCraftAttempt"))) == null,
                "Thunderbolt 2 under the injections of Thunderbolt 1 is unknown");
        check(AuditedMixins.term("other.Mixin", mixin(method(INJECT, "computePlan"))) == null,
                "a class never read has no term, whatever it injects");
    }

    private static void conditional(String name, PlanningTerm term, MethodNode... read) {
        check(AuditedMixins.term(name, mixin(read)) == term, name + " as read asks for " + term);
        check(!AuditedMixins.neutral(name, mixin(read)), name + " is not neutral on every network");
        check(AuditedMixins.term(name, mixin(List.of(read).subList(1, read.length).toArray(new MethodNode[0]))) == null,
                name + " without one of its injections is unknown");
        ClassNode more = mixin(read);
        more.methods.add(method(INJECT, "getMissingItems"));
        check(AuditedMixins.term(name, more) == null, name + " with an injection more is unknown");
    }

    /** What the mixins of an installed pack leave together: every term of theirs, and nothing with one unknown. */
    private static void gates() {
        PlanningGate insane = PlanningVetoes.mixinGate(INSANE_MOVED, mixin(method(INJECT, "request"),
                method(MODIFY_VARIABLE, "request"), method(REDIRECT, "request")), false);
        PlanningGate thunderbolt = PlanningVetoes.mixinGate(THUNDERBOLT_2, mixin(method(INJECT, "run"),
                method(WRAP_OPERATION, "run"), method(INJECT, "runCraftAttempt"), method(INJECT, "handlePausing")), false);
        PlanningGate composite = PlanningVetoes.mixinGate(COMPOSITE, mixin(method(INJECT, "computePlan")), false);
        PlanningGate unknown = PlanningVetoes.mixinGate("other.Mixin", mixin(method(INJECT, "computePlan")), false);
        check(insane.equals(PlanningGate.CLEAR), "a neutral mixin asks nothing");
        PlanningGate pack = insane.and(thunderbolt).and(composite);
        Set<PlanningTerm> both = Set.of(PlanningTerm.THUNDERBOLT_STANDARD, PlanningTerm.NO_COMPOSITES);
        check(!pack.vetoed() && pack.terms().equals(both), "the pack asks for both terms: " + pack);
        check(pack.allows(both::contains), "allowed where both hold");
        for (PlanningTerm held : both) {
            check(!pack.allows(term -> term == held), "not allowed where only " + held + " holds");
        }
        check(!pack.allows(term -> false), "not allowed where neither holds");
        check(PlanningGate.CLEAR.allows(term -> false), "with no mixin nothing is asked");
        check(unknown.vetoed() && !unknown.allows(term -> true), "an unknown mixin leaves nothing to ACO");
        check(!pack.and(unknown).allows(term -> true) && !unknown.and(pack).allows(term -> true),
                "one unknown mixin closes the gate whatever the others ask");
    }

    /** The mixins above in the jars of {@code libs/}, if any, are the ones read. */
    private static void packJars() throws IOException {
        for (String path : System.getProperty("aco.packJars", "").split(File.pathSeparator)) {
            if (!path.isEmpty()) {
                try (ZipFile jar = new ZipFile(path)) {
                    for (String name : List.of(INSANE, INSANE_MOVED, THUNDERBOLT, THUNDERBOLT_2, THUNDERBOLT_2_SERVICE,
                            COMPOSITE, COMPOSITE_NODE)) {
                        packed(jar, name);
                    }
                }
            }
        }
    }

    private static void packed(ZipFile jar, String name) throws IOException {
        ZipEntry entry = jar.getEntry(name.replace('.', '/') + ".class");
        if (entry != null) {
            ClassNode node = new ClassNode();
            new ClassReader(jar.getInputStream(entry).readAllBytes()).accept(node, 0);
            PlanningGate gate = PlanningVetoes.mixinGate(name, node, THUNDERBOLT_2_SERVICE.equals(name));
            check(!gate.vetoed(), jar.getName() + ": " + name + " injects " + AuditedMixins.injections(node));
            System.out.println("    " + new File(jar.getName()).getName() + ": " + name + " as read, asks " + gate.terms());
        }
    }

    private static ClassNode mixin(MethodNode... methods) {
        ClassNode node = new ClassNode();
        node.methods.addAll(List.of(methods));
        return node;
    }

    private static MethodNode method(String injector, String target) {
        MethodNode method = new MethodNode();
        method.name = "aco$fixture";
        AnnotationNode annotation = new AnnotationNode(injector);
        annotation.values = new java.util.ArrayList<>(List.of("method", List.of(target)));
        method.visibleAnnotations = new java.util.ArrayList<>(List.of(annotation));
        return method;
    }
}
