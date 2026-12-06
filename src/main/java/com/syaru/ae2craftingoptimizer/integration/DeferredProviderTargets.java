package com.syaru.ae2craftingoptimizer.integration;

import java.util.IdentityHashMap;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

/** Keeps AE2's live receiver probes and allocates the lane table only when a wrapper exists. */
public final class DeferredProviderTargets implements Opcodes {
    private static final String MAP = "java/util/IdentityHashMap";
    private static final String SELF = "com/syaru/ae2craftingoptimizer/integration/DeferredProviderTargets";
    private static final String TARGET = "appeng/helpers/patternprovider/PatternProviderTargetCache";

    private DeferredProviderTargets() {}

    public static boolean install(ClassNode target) {
        if (!TARGET.equals(target.name)) return false;
        for (var method : target.methods) {
            if (!method.name.equals("find") || !method.desc.equals("()Lappeng/helpers/patternprovider/PatternProviderTarget;")) continue;
            TypeInsnNode allocation = null;
            MethodInsnNode put = null;
            MethodInsnNode size = null;
            for (var insn : method.instructions) {
                if (insn instanceof TypeInsnNode type && type.getOpcode() == NEW && MAP.equals(type.desc)) {
                    if (allocation != null) return false;
                    allocation = type;
                }
                if (insn instanceof MethodInsnNode call && MAP.equals(call.owner) && call.getOpcode() == INVOKEVIRTUAL) {
                    if (call.name.equals("put") && call.desc.equals("(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;") && put == null) put = call;
                    else if (call.name.equals("size") && call.desc.equals("()I") && size == null) size = call;
                    else return false;
                }
            }
            if (allocation == null || put == null || size == null) return false;
            var dup = nextOp(allocation);
            var capacity = nextOp(dup);
            var constructor = nextOp(capacity);
            if (!opcode(dup, DUP) || !opcode(capacity, ICONST_2)
                    || !call(constructor, INVOKESPECIAL, MAP, "<init>", "(I)V")
                    || !(nextOp(constructor) instanceof VarInsnNode store) || store.getOpcode() != ASTORE
                    || !opcode(nextOp(put), POP) || !(nextOp(size) instanceof JumpInsnNode empty)
                    || empty.getOpcode() != IFLE || !opcode(nextOp(empty.label), ACONST_NULL)
                    || !opcode(nextOp(nextOp(empty.label)), ARETURN)) return false;
            int table = store.var;
            var wrapperRead = previousOp(put);
            var cast = previousOp(wrapperRead);
            var getKey = previousOp(cast);
            var entryRead = previousOp(getKey);
            var putRead = previousOp(entryRead);
            var sizeRead = previousOp(size);
            if (!local(putRead, ALOAD, table) || !local(sizeRead, ALOAD, table)
                    || !opcode(wrapperRead, ALOAD) || !opcode(entryRead, ALOAD)
                    || !(cast instanceof TypeInsnNode type) || type.getOpcode() != CHECKCAST
                    || !type.desc.equals("appeng/api/stacks/AEKeyType")
                    || !call(getKey, INVOKEINTERFACE, "java/util/Map$Entry", "getKey", "()Ljava/lang/Object;")) return false;
            // Reject additional readers (including an add-on capturing the empty map) and intervening stores.
            var insns = method.instructions;
            if (insns.indexOf(store) >= insns.indexOf(putRead) || insns.indexOf(put) >= insns.indexOf(sizeRead)) return false;
            for (var node = store.getNext(); node != size; node = node.getNext()) {
                if (node instanceof VarInsnNode variable && variable.var == table && node != putRead && node != sizeRead) return false;
            }
            for (var node = insns.getFirst(); node != empty; node = node.getNext()) {
                if (node instanceof JumpInsnNode jump && insns.indexOf(jump.label) > insns.indexOf(empty)
                        && insns.indexOf(jump.label) < insns.indexOf(empty.label)) return false;
            }
            // The discarded put result is the only changed stack usage. The table is non-null at every successful exit.
            var pop = nextOp(put);
            insns.set(allocation, new InsnNode(ACONST_NULL));
            insns.remove(dup);
            insns.remove(capacity);
            insns.remove(constructor);
            insns.set(put, new MethodInsnNode(INVOKESTATIC, SELF, "put",
                    "(Ljava/util/IdentityHashMap;Ljava/lang/Object;Ljava/lang/Object;)Ljava/util/IdentityHashMap;"));
            insns.set(pop, new VarInsnNode(ASTORE, table));
            insns.set(size, new MethodInsnNode(INVOKESTATIC, SELF, "size", "(Ljava/util/IdentityHashMap;)I"));
            return true;
        }
        return false;
    }

    public static <K, V> IdentityHashMap<K, V> put(IdentityHashMap<K, V> map, K key, V wrapper) {
        var current = map == null ? new IdentityHashMap<K, V>(2) : map;
        current.put(key, wrapper);
        return current;
    }

    public static int size(IdentityHashMap<?, ?> map) {
        return map == null ? 0 : map.size();
    }

    private static boolean call(AbstractInsnNode node, int opcode, String owner, String name, String desc) {
        return node instanceof MethodInsnNode method && method.getOpcode() == opcode && owner.equals(method.owner)
                && name.equals(method.name) && desc.equals(method.desc);
    }

    private static boolean local(AbstractInsnNode node, int opcode, int variable) {
        return node instanceof VarInsnNode access && access.getOpcode() == opcode && access.var == variable;
    }

    private static boolean opcode(AbstractInsnNode node, int opcode) {
        return node != null && node.getOpcode() == opcode;
    }

    private static AbstractInsnNode nextOp(AbstractInsnNode node) {
        do { node = node == null ? null : node.getNext(); } while (node != null && node.getOpcode() < 0);
        return node;
    }

    private static AbstractInsnNode previousOp(AbstractInsnNode node) {
        do { node = node == null ? null : node.getPrevious(); } while (node != null && node.getOpcode() < 0);
        return node;
    }
}
