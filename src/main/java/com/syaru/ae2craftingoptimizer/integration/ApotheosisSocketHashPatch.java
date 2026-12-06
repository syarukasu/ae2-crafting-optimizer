package com.syaru.ae2craftingoptimizer.integration;

import static org.objectweb.asm.Opcodes.*;

import java.util.Arrays;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

/** Computes the original two-field hash without the temporary array or boxed socket count. */
public final class ApotheosisSocketHashPatch {
    private static final String OWNER = "dev/shadowsoffire/apotheosis/adventure/socket/SocketHelper";
    private static final String STACK = "net/minecraft/world/item/ItemStack";
    private static final String HASH = "(L" + STACK + ";)I";
    private static final String TAG = "(Ljava/lang/String;)Lnet/minecraft/nbt/CompoundTag;";
    private static final int[] NATIVE = {ICONST_2, ANEWARRAY, DUP, ICONST_0, ALOAD, LDC, INVOKEVIRTUAL, AASTORE,
            DUP, ICONST_1, ALOAD, INVOKESTATIC, INVOKESTATIC, AASTORE, INVOKESTATIC, IRETURN};

    private ApotheosisSocketHashPatch() {}

    public static boolean install(ClassNode target) {
        if (!OWNER.equals(target.name)) return false;
        for (var method : target.methods) {
            if (method.name.equals("hashSockets") && method.desc.equals(HASH)) return patch(method);
        }
        return false;
    }

    private static boolean patch(MethodNode method) {
        var instructions = method.instructions;
        var body = Arrays.stream(instructions.toArray()).filter(op -> op.getOpcode() >= 0).toList();
        if (body.size() != NATIVE.length || !method.tryCatchBlocks.isEmpty()) return false;
        for (int i = 0; i < NATIVE.length; i++) if (body.get(i).getOpcode() != NATIVE[i]) return false;
        if (!((TypeInsnNode) body.get(1)).desc.equals("java/lang/Object")
                || ((VarInsnNode) body.get(4)).var != 0 || ((VarInsnNode) body.get(10)).var != 0
                || !"affix_data".equals(((LdcInsnNode) body.get(5)).cst)
                || !(call(body.get(6), STACK, "m_41737_", TAG) || call(body.get(6), STACK, "getTagElement", TAG))
                || !call(body.get(11), OWNER, "getSockets", HASH)
                || !call(body.get(12), "java/lang/Integer", "valueOf", "(I)Ljava/lang/Integer;")
                || !call(body.get(14), "java/util/Objects", "hash", "([Ljava/lang/Object;)I")) return false;

        for (int i : new int[]{0, 1, 2, 3, 7, 8, 9, 12, 13}) instructions.remove(body.get(i));
        // Read the same affix-data reference, post the socket event, then hash after its callbacks.
        var hash = new InsnList();
        hash.add(new InsnNode(SWAP));
        hash.add(new MethodInsnNode(INVOKESTATIC, "java/util/Objects", "hashCode", "(Ljava/lang/Object;)I"));
        hash.add(new IntInsnNode(BIPUSH, 31));
        hash.add(new InsnNode(IADD));
        hash.add(new IntInsnNode(BIPUSH, 31));
        hash.add(new InsnNode(IMUL));
        hash.add(new InsnNode(IADD));
        instructions.insertBefore(body.get(14), hash);
        instructions.remove(body.get(14));
        return true;
    }

    private static boolean call(AbstractInsnNode instruction, String owner, String name, String descriptor) {
        return instruction instanceof MethodInsnNode method && method.owner.equals(owner)
                && method.name.equals(name) && method.desc.equals(descriptor);
    }
}
