package com.syaru.ae2craftingoptimizer.integration;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

/** Replaces only the two consecutive Guava calls, keeping the native map and copy callback on the stack. */
public final class CompoundTagCopyPatch {
    private static final String MAPS = "com/google/common/collect/Maps";
    private static final String TRANSFORM = "(Ljava/util/Map;Lcom/google/common/base/Function;)Ljava/util/Map;";
    private static final String NEW_HASH_MAP = "(Ljava/util/Map;)Ljava/util/HashMap;";
    private static final String DIRECT_COPY = "(Ljava/util/Map;Lcom/google/common/base/Function;)Ljava/util/HashMap;";

    private CompoundTagCopyPatch() {}

    public static boolean install(ClassNode target) {
        if (!target.name.equals("net/minecraft/nbt/CompoundTag")) return false;
        for (var method : target.methods) {
            if (method.desc.equals("()Lnet/minecraft/nbt/CompoundTag;")
                    && (method.name.equals("copy") || method.name.equals("m_6426_"))) {
                return patch(method);
            }
        }
        return false;
    }

    private static boolean patch(MethodNode method) {
        MethodInsnNode transform = null;
        MethodInsnNode constructor = null;
        for (var instruction : method.instructions) {
            if (instruction instanceof MethodInsnNode call && isMapsCall(call, "transformValues", TRANSFORM)
                    && call.getNext() instanceof MethodInsnNode next && isMapsCall(next, "newHashMap", NEW_HASH_MAP)) {
                if (transform != null) return false;
                transform = call;
                constructor = next;
            }
        }
        if (transform == null) return false;
        method.instructions.set(transform, new MethodInsnNode(Opcodes.INVOKESTATIC,
                "com/syaru/ae2craftingoptimizer/optimization/CompoundTagCopy", "copy", DIRECT_COPY, false));
        method.instructions.remove(constructor);
        return true;
    }

    private static boolean isMapsCall(MethodInsnNode call, String name, String descriptor) {
        return call.getOpcode() == Opcodes.INVOKESTATIC && call.owner.equals(MAPS)
                && call.name.equals(name) && call.desc.equals(descriptor);
    }
}
