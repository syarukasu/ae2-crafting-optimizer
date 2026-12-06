package com.syaru.ae2craftingoptimizer.integration;

import java.util.Arrays;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

public final class MekanismNativeSlotDispatchRewrite implements Opcodes {
    private static final String MANAGER = "mekanism/common/capabilities/resolver/manager/ItemHandlerManager";
    private static final String DIRECTION = "Lnet/minecraft/core/Direction;";
    private static volatile boolean nativeWarmDirection;

    private MekanismNativeSlotDispatchRewrite() {}

    public static boolean hasNativeWarmDirection() { return nativeWarmDirection; }

    public static boolean apply(ClassNode target) {
        nativeWarmDirection = nativeWarmDirection(target);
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

    private static boolean nativeWarmDirection(ClassNode owner) {
        var directional = finalMethod(owner, "isDirectional", "()Z");
        var direction = finalMethod(owner, "getDirection", "()" + DIRECTION);
        if (directional == null || direction == null) return false;
        var predicate = code(directional);
        var getter = code(direction);
        return predicate.length == 3 && receiver(predicate[0])
                && field(predicate[1], owner, "isDirectional", "Z") && predicate[2].getOpcode() == IRETURN
                && getter.length > 9 && receiver(getter[0])
                && getter[1] instanceof MethodInsnNode call && call.getOpcode() == INVOKEVIRTUAL
                && call.owner.equals(owner.name) && call.name.equals(directional.name) && call.desc.equals(directional.desc)
                && getter[2] instanceof JumpInsnNode nonDirectional && nonDirectional.getOpcode() == IFEQ
                && direction.instructions.indexOf(nonDirectional.label) > direction.instructions.indexOf(getter[8])
                && receiver(getter[3]) && field(getter[4], owner, "cachedDirection", DIRECTION)
                && getter[5] instanceof JumpInsnNode cold && cold.getOpcode() == IFNULL
                && direction.instructions.indexOf(cold.label) > direction.instructions.indexOf(getter[8])
                && receiver(getter[6]) && field(getter[7], owner, "cachedDirection", DIRECTION)
                && getter[8].getOpcode() == ARETURN;
    }

    private static MethodNode finalMethod(ClassNode owner, String name, String descriptor) {
        return owner.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(descriptor)
                && (m.access & (ACC_FINAL | ACC_STATIC | ACC_SYNCHRONIZED)) == ACC_FINAL
                && m.tryCatchBlocks.isEmpty()).findFirst().orElse(null);
    }

    private static AbstractInsnNode[] code(MethodNode method) {
        return Arrays.stream(method.instructions.toArray()).filter(i -> i.getOpcode() >= 0)
                .toArray(AbstractInsnNode[]::new);
    }

    private static boolean receiver(AbstractInsnNode instruction) {
        return instruction instanceof VarInsnNode load && load.getOpcode() == ALOAD && load.var == 0;
    }

    private static boolean field(AbstractInsnNode instruction, ClassNode owner, String name, String descriptor) {
        return instruction instanceof FieldInsnNode field && field.getOpcode() == GETFIELD
                && field.owner.equals(owner.name) && field.name.equals(name) && field.desc.equals(descriptor);
    }
}
