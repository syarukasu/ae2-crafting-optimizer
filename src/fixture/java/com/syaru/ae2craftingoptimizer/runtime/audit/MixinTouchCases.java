package com.syaru.ae2craftingoptimizer.runtime.audit;

import com.syaru.ae2craftingoptimizer.runtime.bulk.PlainProviders;
import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * A foreign mixin turns a fast path off by the methods it changes ({@link MixinTouch}), not by its name: hooks beside
 * the guarded methods pass, whoever they are of; a hook on one, an overwrite with or without its annotation and
 * whatever cannot be read do not.
 */
public final class MixinTouchCases {
    private static final String MIXIN = "Lorg/spongepowered/asm/mixin/";
    private static final String INJECT = MIXIN + "injection/Inject;";
    private static final String WRAP = "Lcom/llamalad7/mixinextras/injector/wrapoperation/WrapOperation;";
    private static final String OTHER = "Lsome/library/InjectSomehow;";
    private static final String ADV = "net/pedroksl/advanced_ae/mixins/";
    private static final Set<String> PUSH = Set.of("pushPattern", "isBusy");

    private MixinTouchCases() {
    }

    public static void run() {
        check(!touches(hook(INJECT, "writeToNBT"), hook(INJECT, "<init>"), plain("getUpgrades")), "hooks beside a push pass");
        check(!touches(marked("isBusy", MIXIN + "Shadow;"), marked("pushPattern", MIXIN + "Unique;")),
                "a shadow and a unique member replace nothing");
        for (String selector : new String[] {"pushPattern", "pushPattern(Lx;)Z", "Lappeng/X;pushPattern(Lx;)Z", "pushPattern*",
                "/push.*/", "@MixinSquared:Handler", "*"}) {
            check(touches(hook(INJECT, selector)), "an injector into " + selector);
            check(touches(hook(WRAP, selector)), "a MixinExtras injector into " + selector);
        }
        check(touches(hook(OTHER, "pushPattern")), "an unknown library's injector");
        check(touches(hook(INJECT)), "an injector that names no method");
        check(touches(marked("pushPattern", MIXIN + "Overwrite;")), "an overwrite");
        check(touches(plain("isBusy")), "a merged method of a guarded name");
        ClassNode soft = mixin(plain("x$isBusy"));
        soft.invisibleAnnotations = List.of(new AnnotationNode(MIXIN + "Implements;"));
        check(MixinTouch.touches(soft, PUSH), "a soft implementation");
        check(!MixinTouch.touches(mixin(), Set.of("<init>")), "the mixin's own constructor changes none");
        check(MixinTouch.touches(mixin(hook(INJECT, "<init>")), Set.of("<init>")), "a hook in the target's constructor");
        advancedAe();
        System.out.println("  foreign mixins judged by the methods they change");
    }

    /** AdvancedAE's own mixins, as released: none changes AE2's push, its service overwrite does change the insertion. */
    private static void advancedAe() {
        check(!MixinTouch.touches(read(ADV + "MixinPatternProviderLogic"), PlainProviders.REPLACED),
                "AdvancedAE leaves out sides through getActiveSides, which a bulk push calls");
        check(MixinTouch.touches(read(ADV + "MixinPatternProviderLogic"), Set.of("getActiveSides")), "and nothing else");
        check(MixinTouch.touches(read(ADV + "cpu/MixinCraftingService"), Set.of("insertIntoCpus")), "its insertion is its own");
        check(!MixinTouch.touches(read(ADV + "appflux/MixinAdvPatternProviderLogic"), PlainProviders.REPLACED),
                "AppFlux's upgrades beside the push");
    }

    private static ClassNode read(String name) {
        try (InputStream input = ClassLoader.getSystemResourceAsStream(name + ".class")) {
            check(input != null, name + " on the class path");
            ClassNode node = new ClassNode();
            new ClassReader(input).accept(node, 0);
            return node;
        } catch (IOException unreadable) {
            throw new AssertionError(name, unreadable);
        }
    }

    private static boolean touches(MethodNode... methods) {
        return MixinTouch.touches(mixin(methods), PUSH);
    }

    private static ClassNode mixin(MethodNode... methods) {
        ClassNode node = new ClassNode();
        node.methods.add(plain("<init>"));
        node.methods.addAll(List.of(methods));
        return node;
    }

    private static MethodNode plain(String name) {
        MethodNode method = new MethodNode();
        method.name = name;
        return method;
    }

    private static MethodNode marked(String name, String annotation) {
        MethodNode method = plain(name);
        method.visibleAnnotations = new ArrayList<>(List.of(new AnnotationNode(annotation)));
        return method;
    }

    private static MethodNode hook(String injector, String... targets) {
        MethodNode method = marked("fixture$hook", injector);
        method.visibleAnnotations.get(0).values = new ArrayList<>(List.of("method", List.of(targets)));
        return method;
    }
}
