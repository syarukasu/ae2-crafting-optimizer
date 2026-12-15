package com.syaru.ae2craftingoptimizer.compat;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.objectweb.asm.Handle;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * The synthetic lambda bodies a {@link CompatSlice} depends on, without javac's numbering. A member
 * {@code lambda$name$*} selects every lambda body reached from the selected methods whose javac name starts
 * with {@code lambda$name$}; each is renamed {@code lambda$name$k}, k counting in the order the selected
 * methods (in class order, then the lambda bodies themselves) first refer to it, and every reference is
 * renamed with it. A lambda renumbered by another javac, or moved in the class, keeps its fingerprint; a
 * change of its body does not. A slice with no such member is read exactly as before. Cold path: class
 * loading only.
 */
final class LambdaNames {
    private static final String WILDCARD = "*";

    private LambdaNames() {
    }

    /**
     * Renames in {@code node} the lambda bodies {@code selected} names by wildcard, and the references to
     * them; returns them in their new order (empty when no member is a wildcard).
     */
    static List<MethodNode> normalize(ClassNode node, Set<String> selected) {
        List<String> prefixes = prefixes(selected);
        if (prefixes.isEmpty()) {
            return List.of();
        }
        Map<String, MethodNode> bodies = new HashMap<>();
        ArrayDeque<MethodNode> queue = new ArrayDeque<>();
        for (MethodNode method : node.methods) {
            if (prefix(prefixes, method.name) != null) {
                bodies.put(method.name + method.desc, method);
            } else if (selected.contains(method.name)) {
                queue.add(method);
            }
        }
        return new Walk(node.name, prefixes, bodies).run(queue);
    }

    private static List<String> prefixes(Set<String> selected) {
        List<String> prefixes = new ArrayList<>();
        for (String member : selected) {
            if (member.startsWith("lambda$") && member.endsWith(WILDCARD)) {
                prefixes.add(member.substring(0, member.length() - WILDCARD.length()));
            }
        }
        return prefixes;
    }

    private static String prefix(List<String> prefixes, String name) {
        for (String prefix : prefixes) {
            if (name.startsWith(prefix)) {
                return prefix;
            }
        }
        return null;
    }

    /** One renaming pass over a class: the bodies found, in order, and the next number of each prefix. */
    private static final class Walk {
        private final String owner;
        private final List<String> prefixes;
        private final Map<String, MethodNode> bodies;
        private final Map<String, Integer> next = new HashMap<>();
        private final List<MethodNode> found = new ArrayList<>();

        Walk(String owner, List<String> prefixes, Map<String, MethodNode> bodies) {
            this.owner = owner;
            this.prefixes = prefixes;
            this.bodies = bodies;
        }

        List<MethodNode> run(ArrayDeque<MethodNode> queue) {
            while (!queue.isEmpty()) {
                MethodNode method = queue.poll();
                for (AbstractInsnNode insn : method.instructions) {
                    if (insn instanceof InvokeDynamicInsnNode call) {
                        rename(call.bsmArgs, queue);
                    }
                }
            }
            return found;
        }

        private void rename(Object[] args, ArrayDeque<MethodNode> queue) {
            for (int i = 0; i < args.length; i++) {
                if (args[i] instanceof Handle handle && owner.equals(handle.getOwner())) {
                    args[i] = renamed(handle, queue);
                }
            }
        }

        /** {@code handle} with the new name of the body it calls; a body met first is renamed and queued. */
        private Handle renamed(Handle handle, ArrayDeque<MethodNode> queue) {
            MethodNode body = bodies.remove(handle.getName() + handle.getDesc());
            String prefix = prefix(prefixes, handle.getName());
            if (body != null && prefix != null) {
                int number = next.merge(prefix, 1, Integer::sum) - 1;
                body.name = prefix + number;
                bodies.put("=" + handle.getName() + handle.getDesc(), body);
                found.add(body);
                queue.add(body);
            }
            MethodNode known = bodies.get("=" + handle.getName() + handle.getDesc());
            return known == null ? handle
                    : new Handle(handle.getTag(), owner, known.name, handle.getDesc(), handle.isInterface());
        }
    }
}
