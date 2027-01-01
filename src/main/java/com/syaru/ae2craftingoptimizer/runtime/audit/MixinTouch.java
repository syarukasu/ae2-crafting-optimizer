package com.syaru.ae2craftingoptimizer.runtime.audit;

import java.util.List;
import java.util.Set;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * Whether a mixin of another mod changes one of the methods of its target that a fast path stands for. A gate that asks
 * this goes by what the mixin does, not by its name: an add-on that renames its mixins, or adds one that saves its own
 * data beside AE2's, turns nothing off, and one that hooks a method the fast path would skip does, known or not. What
 * cannot be read (a selector that is no plain method name, an injector that names none, {@code @Implements}) counts as
 * a change.
 */
final class MixinTouch {
    private static final String MIXIN = "Lorg/spongepowered/asm/mixin/";
    private static final String IMPLEMENTS = MIXIN + "Implements;";
    private static final String INJECT = MIXIN + "injection/Inject;";
    /** Members of the mixin that stand for the target's own, or never replace one of them. */
    private static final Set<String> OWN = Set.of(MIXIN + "Shadow;", MIXIN + "Unique;", MIXIN + "gen/Accessor;",
            MIXIN + "gen/Invoker;");

    private MixinTouch() {
    }

    /** Whether {@code mixin} injects into, overwrites or merges a method of one of the names {@code guarded}. */
    static boolean touches(ClassNode mixin, Set<String> guarded) {
        if (softens(mixin)) {
            return true;
        }
        for (MethodNode method : mixin.methods) {
            if (injects(method.visibleAnnotations, guarded) || injects(method.invisibleAnnotations, guarded)
                    || guarded.contains(method.name) && merged(method)) {
                return true;
            }
        }
        return false;
    }

    /** Whether the mixin merges methods under a name of their interface ({@code @Implements}), which no method shows. */
    static boolean softens(ClassNode mixin) {
        return annotated(mixin.visibleAnnotations, IMPLEMENTS) || annotated(mixin.invisibleAnnotations, IMPLEMENTS);
    }

    /** Whether the method goes into the target under its own name: an overwrite, annotated or not, no constructor. */
    static boolean merged(MethodNode method) {
        return !method.name.startsWith("<") && !handler(method.visibleAnnotations) && !handler(method.invisibleAnnotations);
    }

    private static boolean handler(List<AnnotationNode> annotations) {
        for (int i = 0; annotations != null && i < annotations.size(); i++) {
            if (OWN.contains(annotations.get(i).desc) || injector(annotations.get(i))) {
                return true;
            }
        }
        return false;
    }

    /** Whether {@code method} is a hook on, or stands in for, a method of one of the names {@code guarded}. */
    static boolean hooks(MethodNode method, Set<String> guarded) {
        return injects(method.visibleAnnotations, guarded) || injects(method.invisibleAnnotations, guarded)
                || guarded.contains(method.name) && merged(method);
    }

    /** Whether {@code method} is called beside the code it hooks ({@code @Inject}), not in place of some of it. */
    static boolean injected(MethodNode method) {
        return annotated(method.visibleAnnotations, INJECT) || annotated(method.invisibleAnnotations, INJECT);
    }

    private static boolean injects(List<AnnotationNode> annotations, Set<String> guarded) {
        for (int i = 0; annotations != null && i < annotations.size(); i++) {
            if (injects(annotations.get(i), guarded)) {
                return true;
            }
        }
        return false;
    }

    /** Whether the annotation is an injector into one of {@code guarded}, or one whose targets cannot be read. */
    static boolean injects(AnnotationNode annotation, Set<String> guarded) {
        return injector(annotation) && targets(MixinTargets.methods(annotation), guarded);
    }

    private static boolean targets(List<String> names, Set<String> guarded) {
        for (String name : names) {
            if (guarded.contains(name) || !plain(name)) {
                return true;
            }
        }
        return names.isEmpty();
    }

    /** An injector of Mixin or MixinExtras, or of any other library that names target methods the same way. */
    private static boolean injector(AnnotationNode annotation) {
        return PlanningVetoes.injector(annotation.desc) || annotation.values != null && annotation.values.contains("method");
    }

    private static boolean annotated(List<AnnotationNode> annotations, String desc) {
        for (int i = 0; annotations != null && i < annotations.size(); i++) {
            if (desc.equals(annotations.get(i).desc)) {
                return true;
            }
        }
        return false;
    }

    /** Whether {@code name} is a method's name, no pattern. */
    static boolean plain(String name) {
        if ("<init>".equals(name) || "<clinit>".equals(name)) {
            return true;
        }
        for (int i = 0; i < name.length(); i++) {
            if (!Character.isJavaIdentifierPart(name.charAt(i))) {
                return false;
            }
        }
        return !name.isEmpty();
    }
}
