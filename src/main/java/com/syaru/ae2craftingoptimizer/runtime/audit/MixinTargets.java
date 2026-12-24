package com.syaru.ae2craftingoptimizer.runtime.audit;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.List;
import org.objectweb.asm.tree.AnnotationNode;

/**
 * Reads an injector annotation of a mixin class as the class file holds it ({@code @Inject},
 * {@code @Redirect}, MixinExtras' injectors, ...): the names of the methods it targets and whether each of its
 * injection points is the method's HEAD.
 */
final class MixinTargets {
    private MixinTargets() {
    }

    /**
     * The names of the target methods: a selector {@code name}, {@code name(desc)}, {@code Lowner;name(desc)} or
     * {@code name*} (every method of the name) gives {@code name}.
     */
    static List<String> methods(AnnotationNode annotation) {
        ObjectArrayList<String> names = new ObjectArrayList<>();
        for (Object selector : values(annotation, "method")) {
            if (selector instanceof String text) {
                names.add(name(text));
            }
        }
        return names;
    }

    private static String name(String selector) {
        int desc = selector.indexOf('(');
        String head = desc < 0 ? selector : selector.substring(0, desc);
        int owner = head.lastIndexOf(';');
        String name = owner < 0 ? head : head.substring(owner + 1);
        return name.length() > 1 && name.endsWith("*") ? name.substring(0, name.length() - 1) : name;
    }

    /** Whether the annotation names injection points and each of them is HEAD. */
    static boolean atHead(AnnotationNode annotation) {
        List<Object> points = values(annotation, "at");
        for (Object point : points) {
            if (!(point instanceof AnnotationNode at) || !values(at, "value").contains("HEAD")) {
                return false;
            }
        }
        return !points.isEmpty();
    }

    /** Whether the annotation names injection points and the target of each holds one of {@code targets}. */
    static boolean at(AnnotationNode annotation, List<String> targets) {
        List<Object> points = values(annotation, "at");
        for (Object point : points) {
            if (!(point instanceof AnnotationNode at) || !holds(values(at, "target"), targets)) {
                return false;
            }
        }
        return !points.isEmpty();
    }

    private static boolean holds(List<Object> named, List<String> targets) {
        for (String target : targets) {
            if (named.size() == 1 && String.valueOf(named.get(0)).contains(target)) {
                return true;
            }
        }
        return false;
    }

    /** The values of {@code key}: a single value as a list of one, an array as its elements, none as empty. */
    private static List<Object> values(AnnotationNode annotation, String key) {
        ObjectArrayList<Object> found = new ObjectArrayList<>();
        List<Object> pairs = annotation.values;
        for (int i = 0; pairs != null && i + 1 < pairs.size(); i += 2) {
            if (key.equals(pairs.get(i))) {
                add(found, pairs.get(i + 1));
            }
        }
        return found;
    }

    private static void add(ObjectArrayList<Object> found, Object value) {
        if (value instanceof List<?> list) {
            found.addAll(list);
        } else {
            found.add(value);
        }
    }
}
