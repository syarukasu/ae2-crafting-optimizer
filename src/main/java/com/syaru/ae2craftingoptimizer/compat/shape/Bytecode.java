package com.syaru.ae2craftingoptimizer.compat.shape;

import java.io.IOException;
import java.io.InputStream;
import java.util.function.Function;
import java.util.function.Predicate;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Handle;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * The ASM reads behind the structural compatibility checks ({@link ClassShape}, {@link SortOnceShape}). A class is
 * read without debug data or frames, so line numbers, local names and javac's frame layout never matter. A null
 * owner, name or descriptor matches any; a name ending in {@code *} names a synthetic lambda by its owner method,
 * whatever number javac gave it ({@code lambda$getSidesForData$*}).
 */
public final class Bytecode {
    private Bytecode() {
    }

    /** The class {@code owner} (internal name) as {@code lookup} serves it, or null when absent or unreadable. */
    public static ClassNode read(Function<String, InputStream> lookup, String owner) {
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

    public static FieldNode field(ClassNode node, String name, String desc) {
        for (FieldNode field : node.fields) {
            if (field.name.equals(name) && matches(desc, field.desc)) {
                return field;
            }
        }
        return null;
    }

    public static MethodNode method(ClassNode node, String name, String desc) {
        for (MethodNode method : node.methods) {
            if (named(name, method.name) && matches(desc, method.desc)) {
                return method;
            }
        }
        return null;
    }

    public static boolean contains(MethodNode method, Predicate<AbstractInsnNode> test) {
        return count(method, test) > 0;
    }

    public static int count(MethodNode method, Predicate<AbstractInsnNode> test) {
        int found = 0;
        for (AbstractInsnNode insn : method.instructions) {
            if (test.test(insn)) {
                found++;
            }
        }
        return found;
    }

    /** The position of the first instruction that passes {@code test}, or -1. */
    public static int first(MethodNode method, Predicate<AbstractInsnNode> test) {
        int index = 0;
        for (AbstractInsnNode insn : method.instructions) {
            if (test.test(insn)) {
                return index;
            }
            index++;
        }
        return -1;
    }

    /** A call to the method, or a method reference to it ({@code IItemHandler::getSlots}). */
    public static boolean invokes(AbstractInsnNode insn, String owner, String name, String desc) {
        if (insn instanceof MethodInsnNode call) {
            return matches(owner, call.owner) && named(name, call.name) && matches(desc, call.desc);
        }
        return insn instanceof InvokeDynamicInsnNode dynamic && references(dynamic, owner, name, desc);
    }

    private static boolean references(InvokeDynamicInsnNode dynamic, String owner, String name, String desc) {
        for (Object argument : dynamic.bsmArgs) {
            if (argument instanceof Handle handle && matches(owner, handle.getOwner()) && named(name, handle.getName())
                    && matches(desc, handle.getDesc())) {
                return true;
            }
        }
        return false;
    }

    /** A field instruction with {@code opcode} (GETFIELD, PUTFIELD, GETSTATIC or PUTSTATIC). */
    public static boolean accesses(AbstractInsnNode insn, int opcode, String owner, String name) {
        return insn instanceof FieldInsnNode field && field.getOpcode() == opcode
                && matches(owner, field.owner) && matches(name, field.name);
    }

    /** Whether {@code insn} comes right after the constant instruction {@code constant} (ICONST_0, say). */
    public static boolean after(AbstractInsnNode insn, int constant) {
        AbstractInsnNode before = insn.getPrevious();
        return before != null && before.getOpcode() == constant;
    }

    /** A real instruction (not a label, line number or frame). */
    public static boolean code(AbstractInsnNode insn) {
        return insn.getOpcode() >= 0;
    }

    private static boolean named(String name, String actual) {
        if (name != null && name.endsWith("*")) {
            return actual.startsWith(name.substring(0, name.length() - 1));
        }
        return matches(name, actual);
    }

    private static boolean matches(String wanted, String actual) {
        return wanted == null || wanted.equals(actual);
    }
}
