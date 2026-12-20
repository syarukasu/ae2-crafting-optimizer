package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import java.util.List;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * The audited foreign planning mixins ({@link AuditedMixins}) pass only as read: the same injectors on the same
 * targets. An added injection, another target or another injector kind makes the class unknown (fail-closed).
 */
final class AuditedMixinsCases {
    private static final String INJECT = "Lorg/spongepowered/asm/mixin/injection/Inject;";
    private static final String REDIRECT = "Lorg/spongepowered/asm/mixin/injection/Redirect;";
    private static final String MODIFY_VARIABLE = "Lorg/spongepowered/asm/mixin/injection/ModifyVariable;";
    private static final String MODIFY_EXPRESSION = "Lcom/llamalad7/mixinextras/injector/ModifyExpressionValue;";
    private static final String EAE_PLUS = "com.extendedae_plus.mixin.ae2.CraftingCalculationMixin";
    private static final String INSANE = "jp.main.taikun.insaneae.mixin.crafting.CraftingTreeNodeMixin";
    private static final String THUNDERBOLT = "com.moakiee.thunderbolt.ae2.mixin.CraftingCalculationMixin";

    private AuditedMixinsCases() {
    }

    static void run() {
        check(AuditedMixins.neutral(EAE_PLUS, mixin(method(MODIFY_EXPRESSION, "handlePausing"))),
                "ExtendedAE Plus as read is neutral");
        check(!AuditedMixins.neutral(EAE_PLUS, mixin(method(MODIFY_EXPRESSION, "handlePausing"),
                method(INJECT, "computePlan"))), "an added injection makes ExtendedAE Plus unknown");
        check(!AuditedMixins.neutral(EAE_PLUS, mixin(method(INJECT, "handlePausing"))),
                "another injector kind makes ExtendedAE Plus unknown");
        check(AuditedMixins.neutral(INSANE, mixin(method(INJECT, "request"), method(MODIFY_VARIABLE, "request"),
                method(REDIRECT, "request"))), "InsaneAE as read is neutral");
        check(!AuditedMixins.neutral(INSANE, mixin(method(INJECT, "request"), method(REDIRECT, "request"))),
                "an InsaneAE without one of its injections is not the one read");
        check(AuditedMixins.forUnknownCpus(THUNDERBOLT, mixin(method(INJECT, "run"), method(INJECT, "runCraftAttempt"))),
                "Thunderbolt's calculation mixin as read acts for its own CPUs only");
        check(!AuditedMixins.forUnknownCpus(THUNDERBOLT, mixin(method(INJECT, "run"), method(INJECT, "runCraftAttempt"),
                method(INJECT, "computePlan"))), "a Thunderbolt that targets more is unknown");
        check(!AuditedMixins.neutral("other.Mixin", mixin(method(MODIFY_EXPRESSION, "handlePausing"))),
                "a class never read is never neutral, whatever it injects");
        System.out.println("  audited planning mixins pass only as read");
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
