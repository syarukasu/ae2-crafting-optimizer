package com.syaru.ae2craftingoptimizer.compat;

import java.io.IOException;
import java.io.InputStream;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * Whether AE2's crafting provider index has the shape {@code CraftingSortOnceMixin} relies on (AE2 PR #9000 on
 * 1.20.1): {@code PatternsForKey} caches its sorted patterns ({@code sortedPatterns}) and re-sorts while
 * {@code needsSorting} holds, set by every change of its pattern set and never cleared. Checked by structure, not by
 * a fingerprint, so every AE2 15.x build of that shape qualifies (15.0 to 15.4.12 and AE2-UELM 15.5.0 alike):
 * <ul>
 *   <li>the fields and methods: {@code patterns}, {@code sortedPatterns}, {@code needsSorting}, {@code sortPatterns},
 *       {@code getSortedPatterns}, the latter testing the flag and returning the cache;</li>
 *   <li>every method of the index's classes that changes a {@code patterns} set sets {@code needsSorting} too;</li>
 *   <li>no method but the constructor clears the flag: a build that already sorts once is left as it is.</li>
 * </ul>
 */
final class SortOnceShape {
    static final String MIXIN = "CraftingSortOnceMixin";
    private static final String ROOT = "appeng/me/service/helpers/NetworkCraftingProviders";
    private static final String KEY = ROOT + "$PatternsForKey";
    private static final String[] NEST = {ROOT, ROOT + "$ProviderState", KEY, ROOT + "$PatternInfo",
        ROOT + "$CraftingProviderList"};
    private static final Set<String> MUTATORS = Set.of("add", "remove", "clear", "addAll", "removeAll", "retainAll",
            "removeIf");

    private SortOnceShape() {
    }

    /** Why the mixin does not apply to the classes {@code lookup} reads, or "" when it does. */
    static String problem(Function<String, InputStream> lookup) {
        ClassNode key = read(lookup, KEY);
        String shape = key == null ? "unavailable: " + KEY : keyShape(key);
        return shape.isEmpty() ? nestProblem(lookup, key) : shape;
    }

    private static String nestProblem(Function<String, InputStream> lookup, ClassNode key) {
        for (String owner : NEST) {
            ClassNode node = owner.equals(KEY) ? key : read(lookup, owner);
            if (node == null || !flagsEveryChange(node)) {
                return "a change of the pattern set may leave the sorted cache: " + owner;
            }
        }
        return "";
    }

    private static String keyShape(ClassNode key) {
        if (!members(key)) {
            return "changed: " + KEY + " [patterns sortedPatterns needsSorting sortPatterns getSortedPatterns]";
        }
        String cleared = clearer(key);
        return cleared == null ? "" : "already sorts once: " + KEY + "." + cleared;
    }

    private static boolean members(ClassNode key) {
        MethodNode sorted = method(key, "getSortedPatterns", "()Ljava/util/List;");
        return field(key, "patterns", "Ljava/util/Set;") && field(key, "sortedPatterns", "Ljava/util/List;")
                && field(key, "needsSorting", "Z") && method(key, "sortPatterns", "()V") != null && sorted != null
                && cacheRead(sorted);
    }

    /** The method other than the constructor that clears the flag, or null. */
    private static String clearer(ClassNode key) {
        for (MethodNode method : key.methods) {
            if (!"<init>".equals(method.name) && writesFlag(method, Opcodes.ICONST_0)) {
                return method.name;
            }
        }
        return null;
    }

    /** {@code getSortedPatterns}: reads the flag, may call {@code sortPatterns}, returns {@code sortedPatterns}. */
    private static boolean cacheRead(MethodNode sorted) {
        return contains(sorted, insn -> isField(insn, Opcodes.GETFIELD, "needsSorting"))
                && contains(sorted, insn -> insn instanceof MethodInsnNode call && isSort(call))
                && contains(sorted, insn -> isField(insn, Opcodes.GETFIELD, "sortedPatterns"));
    }

    private static boolean isSort(MethodInsnNode call) {
        return KEY.equals(call.owner) && "sortPatterns".equals(call.name);
    }

    /** Every method of {@code node} that reads a {@code patterns} set and changes a set also sets the flag. */
    private static boolean flagsEveryChange(ClassNode node) {
        for (MethodNode method : node.methods) {
            if (!"<init>".equals(method.name) && changesPatterns(method) && !writesFlag(method, Opcodes.ICONST_1)) {
                return false;
            }
        }
        return true;
    }

    private static boolean changesPatterns(MethodNode method) {
        return contains(method, insn -> isField(insn, Opcodes.GETFIELD, "patterns"))
                && contains(method, SortOnceShape::changesSet);
    }

    private static boolean changesSet(AbstractInsnNode insn) {
        return insn instanceof MethodInsnNode call && "java/util/Set".equals(call.owner) && MUTATORS.contains(call.name);
    }

    /** Whether {@code method} stores the constant {@code constant} (ICONST_0 or ICONST_1) into {@code needsSorting}. */
    private static boolean writesFlag(MethodNode method, int constant) {
        return contains(method, insn -> storesFlag(insn, constant));
    }

    private static boolean storesFlag(AbstractInsnNode insn, int constant) {
        AbstractInsnNode before = insn.getPrevious();
        return isField(insn, Opcodes.PUTFIELD, "needsSorting") && before != null && before.getOpcode() == constant;
    }

    private static boolean isField(AbstractInsnNode insn, int opcode, String name) {
        return insn instanceof FieldInsnNode field && field.getOpcode() == opcode && KEY.equals(field.owner)
                && name.equals(field.name);
    }

    private static boolean contains(MethodNode method, Predicate<AbstractInsnNode> test) {
        for (AbstractInsnNode insn : method.instructions) {
            if (test.test(insn)) {
                return true;
            }
        }
        return false;
    }

    private static boolean field(ClassNode node, String name, String desc) {
        for (var field : node.fields) {
            if (field.name.equals(name) && field.desc.equals(desc)) {
                return true;
            }
        }
        return false;
    }

    private static MethodNode method(ClassNode node, String name, String desc) {
        for (MethodNode method : node.methods) {
            if (method.name.equals(name) && method.desc.equals(desc)) {
                return method;
            }
        }
        return null;
    }

    private static ClassNode read(Function<String, InputStream> lookup, String owner) {
        try (InputStream raw = lookup.apply(owner + ".class")) {
            if (raw == null) {
                return null;
            }
            ClassNode node = new ClassNode();
            new ClassReader(raw).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            return node;
        } catch (IOException | RuntimeException unreadable) {
            return null;
        }
    }
}
