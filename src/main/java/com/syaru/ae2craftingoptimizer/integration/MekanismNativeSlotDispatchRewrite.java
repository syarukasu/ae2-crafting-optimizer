package com.syaru.ae2craftingoptimizer.integration;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

public final class MekanismNativeSlotDispatchRewrite implements Opcodes {
    private static final String MANAGER = "mekanism/common/capabilities/resolver/manager/ItemHandlerManager";
    private static final String DIRECTION = "Lnet/minecraft/core/Direction;";

    private MekanismNativeSlotDispatchRewrite() {}

    public static boolean apply(ClassNode target) {
        var original = target.methods.stream().filter(method -> method.name.equals("getInventorySlots")
                && method.desc.equals("(" + DIRECTION + ")Ljava/util/List;")).findFirst().orElse(null);
        var bridge = target.methods.stream().filter(method -> method.name.equals("aco$verifiedItemManager")
                && method.desc.equals("()L" + MANAGER + ";")).findFirst().orElse(null);
        if (original == null || bridge == null || (original.access & ACC_FINAL) == 0) return false;
        var body = java.util.Arrays.stream(original.instructions.toArray())
                .filter(instruction -> instruction.getOpcode() >= 0).toList();
        if (body.size() != 5 || !(body.get(0) instanceof VarInsnNode owner) || owner.getOpcode() != ALOAD || owner.var != 0
                || !(body.get(1) instanceof FieldInsnNode field) || field.getOpcode() != GETFIELD
                || !field.owner.equals(target.name) || !field.name.equals("itemHandlerManager") || !field.desc.equals("L" + MANAGER + ";")
                || !(body.get(2) instanceof VarInsnNode side) || side.getOpcode() != ALOAD || side.var != 1
                || !(body.get(3) instanceof MethodInsnNode call) || call.getOpcode() != INVOKEVIRTUAL
                || !call.owner.equals(MANAGER) || !call.name.equals("getContainers")
                || !call.desc.equals("(" + DIRECTION + ")Ljava/util/List;") || body.get(4).getOpcode() != ARETURN) return false;
        var empty = java.util.Arrays.stream(bridge.instructions.toArray())
                .filter(instruction -> instruction.getOpcode() >= 0).toList();
        if (empty.size() != 2 || empty.get(0).getOpcode() != ACONST_NULL || empty.get(1).getOpcode() != ARETURN) return false;
        bridge.instructions.insertBefore(empty.get(0), new VarInsnNode(ALOAD, 0));
        bridge.instructions.set(empty.get(0), field.clone(null));
        return true;
    }
}
