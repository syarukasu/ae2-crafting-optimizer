package com.syaru.ae2craftingoptimizer.compat.shape;

import java.util.Set;
import java.util.function.Predicate;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

/**
 * One assumption an optimization makes about a method body, for {@link ClassShape}. Most name one instruction
 * the body must contain ({@code insn}: a call, a field read or write, a constant); the others test the whole body
 * ({@code body}: a constant answer, no field writes, a caught exception, an order of two instructions).
 */
public record Need(String what, Predicate<AbstractInsnNode> insn, Predicate<MethodNode> body) {
    private static final Set<String> MUTATORS = Set.of("put", "putAll", "remove", "clear", "computeIfAbsent",
            "computeIfPresent", "compute", "merge", "replace", "replaceAll", "add", "addAll", "removeAll", "retainAll",
            "removeIf", "set", "pollFirstEntry", "pollLastEntry");

    public boolean test(MethodNode method) {
        return body != null ? body.test(method) : Bytecode.contains(method, insn);
    }

    private static Need contains(String what, Predicate<AbstractInsnNode> insn) {
        return new Need(what, insn, null);
    }

    private static Need whole(String what, Predicate<MethodNode> body) {
        return new Need(what, null, body);
    }

    public static Need calls(String owner, String name, String desc) {
        return contains("calls " + owner + "." + name, insn -> Bytecode.invokes(insn, owner, name, desc));
    }

    public static Need reads(String owner, String field) {
        return contains("reads " + field, insn -> Bytecode.accesses(insn, Opcodes.GETFIELD, owner, field));
    }

    public static Need writes(String owner, String field) {
        return contains("writes " + field, insn -> Bytecode.accesses(insn, Opcodes.PUTFIELD, owner, field));
    }

    public static Need readsStatic(String owner, String field) {
        return contains("reads " + field, insn -> Bytecode.accesses(insn, Opcodes.GETSTATIC, owner, field));
    }

    public static Need writesStatic(String owner, String field) {
        return contains("writes " + field, insn -> Bytecode.accesses(insn, Opcodes.PUTSTATIC, owner, field));
    }

    /** Stores the constant {@code constant} (ICONST_0 or ICONST_1) into the boolean field {@code field}. */
    public static Need stores(String field, int constant) {
        return contains("stores " + (constant == Opcodes.ICONST_1) + " into " + field,
                insn -> Bytecode.accesses(insn, Opcodes.PUTFIELD, null, field) && Bytecode.after(insn, constant));
    }

    public static Need creates(String type) {
        return contains("creates " + type, insn -> insn instanceof TypeInsnNode created
                && created.getOpcode() == Opcodes.NEW && created.desc.equals(type));
    }

    public static Need text(String constant) {
        return contains("uses \"" + constant + "\"", insn -> insn instanceof LdcInsnNode ldc
                && constant.equals(ldc.cst));
    }

    /** The int constant {@code value} (an ICONST, BIPUSH or SIPUSH instruction). */
    public static Need number(int value) {
        return contains("uses the constant " + value, insn -> constant(insn) == value);
    }

    /** The body opens with exactly these opcodes, in order ({@code if (slot == 1) return true}, say). */
    public static Need prefix(String what, int... opcodes) {
        return whole(what, method -> {
            AbstractInsnNode[] code = code(method);
            for (int i = 0; i < opcodes.length; i++) {
                if (i >= code.length || code[i].getOpcode() != opcodes[i]) {
                    return false;
                }
            }
            return true;
        });
    }

    private static int constant(AbstractInsnNode insn) {
        int opcode = insn.getOpcode();
        if (opcode >= Opcodes.ICONST_M1 && opcode <= Opcodes.ICONST_5) {
            return opcode - Opcodes.ICONST_0;
        }
        return insn instanceof IntInsnNode push && opcode != Opcodes.NEWARRAY ? push.operand : Integer.MIN_VALUE;
    }

    public static Need opcode(int opcode) {
        return contains("uses opcode " + opcode, insn -> insn.getOpcode() == opcode);
    }

    /** Any field or method instruction on {@code owner}. */
    public static Need uses(String owner) {
        return contains("uses " + owner, insn -> Bytecode.invokes(insn, owner, null, null)
                || Bytecode.accesses(insn, Opcodes.GETSTATIC, owner, null)
                || Bytecode.accesses(insn, Opcodes.PUTSTATIC, owner, null));
    }

    /**
     * A call that changes the collection held in {@code owner}'s {@code field} (put, add, remove, clear and the like
     * on one of {@code types}): the mutator's nearest field read on {@code owner} before it is {@code field}, as in
     * {@code field.computeIfAbsent(..).add(..)} or a loop over {@code field.entrySet()} that removes entries.
     */
    public static Need changes(String owner, String field, String... types) {
        Set<String> collections = Set.of(types);
        return whole("changes " + field, method -> changed(method, owner, field, collections));
    }

    private static boolean changed(MethodNode method, String owner, String field, Set<String> collections) {
        String last = null;
        for (AbstractInsnNode insn : method.instructions) {
            String read = ownRead(insn, owner);
            if (read != null) {
                last = read;
            } else if (field.equals(last) && mutator(insn, collections)) {
                return true;
            }
        }
        return false;
    }

    /** The name of the field of {@code owner} that {@code insn} reads (GETFIELD), or null. */
    private static String ownRead(AbstractInsnNode insn, String owner) {
        return insn instanceof FieldInsnNode read && read.getOpcode() == Opcodes.GETFIELD && owner.equals(read.owner)
                ? read.name : null;
    }

    private static boolean mutator(AbstractInsnNode insn, Set<String> collections) {
        return insn instanceof MethodInsnNode call && collections.contains(call.owner) && MUTATORS.contains(call.name);
    }

    /** {@code need}, exactly once in the body. */
    public static Need once(Need need) {
        return new Need(need.what() + " once", need.insn(), method -> Bytecode.count(method, need.insn()) == 1);
    }

    /** {@code first} somewhere before the first {@code then} (whose instruction this need names). */
    public static Need before(Need first, Need then) {
        return new Need(first.what() + " before it " + then.what(), then.insn(), method -> {
            int earlier = Bytecode.first(method, first.insn());
            return earlier >= 0 && earlier < Bytecode.first(method, then.insn());
        });
    }

    /** {@code return true} or {@code return false}, nothing else. */
    public static Need constant() {
        return whole("answers a constant", method -> {
            AbstractInsnNode[] code = code(method);
            return code.length == 2 && code[1].getOpcode() == Opcodes.IRETURN
                    && (code[0].getOpcode() == Opcodes.ICONST_0 || code[0].getOpcode() == Opcodes.ICONST_1);
        });
    }

    /** A plain {@code return}. */
    public static Need empty() {
        return whole("does nothing", method -> {
            AbstractInsnNode[] code = code(method);
            return code.length == 1 && code[0].getOpcode() == Opcodes.RETURN;
        });
    }

    /** Writes no field. */
    public static Need pure() {
        return whole("writes no field", method -> !Bytecode.contains(method,
                insn -> insn.getOpcode() == Opcodes.PUTFIELD || insn.getOpcode() == Opcodes.PUTSTATIC));
    }

    /** Calls nothing on {@code owner}. */
    public static Need callsNone(String owner) {
        return whole("calls nothing on " + owner,
                method -> !Bytecode.contains(method, insn -> Bytecode.invokes(insn, owner, null, null)));
    }

    /** Calls nothing on {@code owner} but {@code allowed}. */
    public static Need callsOnly(String owner, String... allowed) {
        Set<String> names = Set.of(allowed);
        return whole("calls only " + names + " on " + owner, method -> !Bytecode.contains(method,
                insn -> insn instanceof MethodInsnNode call && owner.equals(call.owner) && !names.contains(call.name)));
    }

    /** Calls no method but those named {@code allowed}, whatever their owner. */
    public static Need callsAmong(String... allowed) {
        Set<String> names = Set.of(allowed);
        return whole("calls only " + names, method -> !Bytecode.contains(method,
                insn -> insn instanceof MethodInsnNode call && !names.contains(call.name)));
    }

    /** Reads no field of {@code owner} but {@code allowed}. */
    public static Need readsOnly(String owner, String... allowed) {
        Set<String> names = Set.of(allowed);
        return whole("reads only " + names + " of " + owner, method -> !Bytecode.contains(method,
                insn -> insn instanceof FieldInsnNode read && read.getOpcode() == Opcodes.GETFIELD
                        && owner.equals(read.owner) && !names.contains(read.name)));
    }

    /** Catches an exception somewhere in the body. */
    public static Need catches() {
        return whole("catches an exception", method -> !method.tryCatchBlocks.isEmpty());
    }

    private static AbstractInsnNode[] code(MethodNode method) {
        int size = Bytecode.count(method, Bytecode::code);
        AbstractInsnNode[] code = new AbstractInsnNode[size];
        int next = 0;
        for (AbstractInsnNode insn : method.instructions) {
            if (Bytecode.code(insn)) {
                code[next++] = insn;
            }
        }
        return code;
    }
}
