package com.syaru.ae2craftingoptimizer.compat.shape;

import java.io.InputStream;
import java.util.Set;
import java.util.function.Function;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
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
public final class SortOnceShape {
    public static final String MIXIN = "CraftingSortOnceMixin";
    private static final String ROOT = "appeng/me/service/helpers/NetworkCraftingProviders";
    private static final String KEY = ROOT + "$PatternsForKey";
    private static final String[] NEST = {ROOT, ROOT + "$ProviderState", KEY, ROOT + "$PatternInfo",
        ROOT + "$CraftingProviderList"};
    private static final Set<String> MUTATORS = Set.of("add", "remove", "clear", "addAll", "removeAll", "retainAll",
            "removeIf");

    private SortOnceShape() {
    }

    /** Why the mixin does not apply to the classes {@code lookup} reads, or "" when it does. */
    public static String problem(Function<String, InputStream> lookup) {
        ClassNode key = Bytecode.read(lookup, KEY);
        String shape = key == null ? "unavailable: " + KEY : keyShape(key);
        return shape.isEmpty() ? nestProblem(lookup, key) : shape;
    }

    private static String nestProblem(Function<String, InputStream> lookup, ClassNode key) {
        for (String owner : NEST) {
            ClassNode node = owner.equals(KEY) ? key : Bytecode.read(lookup, owner);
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
        MethodNode sorted = Bytecode.method(key, "getSortedPatterns", "()Ljava/util/List;");
        return Bytecode.field(key, "patterns", "Ljava/util/Set;") != null
                && Bytecode.field(key, "sortedPatterns", "Ljava/util/List;") != null
                && Bytecode.field(key, "needsSorting", "Z") != null
                && Bytecode.method(key, "sortPatterns", "()V") != null && sorted != null && cacheRead(sorted);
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
        return Bytecode.contains(sorted, insn -> isField(insn, Opcodes.GETFIELD, "needsSorting"))
                && Bytecode.contains(sorted, insn -> Bytecode.invokes(insn, KEY, "sortPatterns", null))
                && Bytecode.contains(sorted, insn -> isField(insn, Opcodes.GETFIELD, "sortedPatterns"));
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
        return Bytecode.contains(method, insn -> isField(insn, Opcodes.GETFIELD, "patterns"))
                && Bytecode.contains(method, SortOnceShape::changesSet);
    }

    private static boolean changesSet(AbstractInsnNode insn) {
        return insn instanceof MethodInsnNode call && "java/util/Set".equals(call.owner) && MUTATORS.contains(call.name);
    }

    /** Whether {@code method} stores the constant {@code constant} (ICONST_0 or ICONST_1) into {@code needsSorting}. */
    private static boolean writesFlag(MethodNode method, int constant) {
        return Bytecode.contains(method,
                insn -> isField(insn, Opcodes.PUTFIELD, "needsSorting") && Bytecode.after(insn, constant));
    }

    private static boolean isField(AbstractInsnNode insn, int opcode, String name) {
        return Bytecode.accesses(insn, opcode, KEY, name);
    }
}
