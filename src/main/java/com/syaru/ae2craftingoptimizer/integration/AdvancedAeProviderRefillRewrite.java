package com.syaru.ae2craftingoptimizer.integration;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

/** Uses the current frame's provider cursor to avoid a terminal refill and refund. */
public final class AdvancedAeProviderRefillRewrite {
    private static final String CPU = "net/pedroksl/advanced_ae/common/logic/AdvCraftingCPULogic";
    private static final String HELPER = "appeng/crafting/execution/CraftingCpuHelper";
    private static final String EXTRACT_ARGS = "(Lappeng/api/crafting/IPatternDetails;Lappeng/crafting/inv/ICraftingInventory;"
            + "Lnet/minecraft/world/level/Level;Lappeng/api/stacks/KeyCounter;Lappeng/api/stacks/KeyCounter;";
    private static final String PAYLOAD = ")[Lappeng/api/stacks/KeyCounter;";
    private static final String REFILL = "aco$refillNextOrdinaryProvider";
    private static final String REFILL_DESC = EXTRACT_ARGS + "Ljava/util/Iterator;" + PAYLOAD;

    private AdvancedAeProviderRefillRewrite() {}

    public static boolean apply(ClassNode target) {
        if (!CPU.equals(target.name)) return false;
        var refill = target.methods.stream().filter(m -> m.name.endsWith(REFILL)
                && m.desc.equals(REFILL_DESC) && (m.access & Opcodes.ACC_PRIVATE) != 0).toList();
        if (refill.size() != 1) return false;
        for (var method : target.methods) {
            if (!method.name.equals("executeCrafting") || !method.desc.equals("(ILappeng/me/service/CraftingService;"
                    + "Lappeng/api/networking/energy/IEnergyService;Lnet/minecraft/world/level/Level;)I")) continue;
            int refills = 0;
            MethodInsnNode tail = null;
            VarInsnNode arguments = null;
            for (var op : method.instructions) {
                if (!(op instanceof MethodInsnNode call) || call.getOpcode() != Opcodes.INVOKESTATIC
                        || !call.owner.equals(HELPER) || !call.name.equals("extractPatternInputs")
                        || !call.desc.equals(EXTRACT_ARGS + PAYLOAD)) continue;
                refills++;
                var store = nextOpcode(call);
                if (!variable(store, Opcodes.ASTORE, 12) || !(nextOpcode(store) instanceof JumpInsnNode loop)
                        || loop.getOpcode() != Opcodes.GOTO || !variable(nextOpcode(loop.label), Opcodes.ALOAD, 13)
                        || !(nextOpcode(nextOpcode(loop.label)) instanceof MethodInsnNode hasNext)
                        || !hasNext.owner.equals("java/util/Iterator") || !hasNext.name.equals("hasNext")
                        || !hasNext.desc.equals("()Z")) continue;
                var containers = previousOpcode(call);
                var expected = previousOpcode(containers);
                var level = previousOpcode(expected);
                var inventory = previousOpcode(level);
                var cpu = previousOpcode(inventory);
                var pattern = previousOpcode(cpu);
                if (!variable(containers, Opcodes.ALOAD, 11) || !variable(expected, Opcodes.ALOAD, 10)
                        || !variable(level, Opcodes.ALOAD, 4) || !variable(cpu, Opcodes.ALOAD, 0)
                        || !variable(pattern, Opcodes.ALOAD, 9) || !(inventory instanceof FieldInsnNode field)
                        || field.getOpcode() != Opcodes.GETFIELD || !field.owner.equals(CPU)
                        || !field.name.equals("inventory") || !field.desc.equals("Lappeng/crafting/inv/ListCraftingInventory;")) {
                    return false;
                }
                tail = call;
                arguments = (VarInsnNode) pattern;
            }
            if (refills != 2 || tail == null || arguments == null) return false;
            method.instructions.insertBefore(arguments, new VarInsnNode(Opcodes.ALOAD, 0));
            method.instructions.insertBefore(tail, new VarInsnNode(Opcodes.ALOAD, 13));
            method.instructions.set(tail, new MethodInsnNode(Opcodes.INVOKESPECIAL, CPU,
                    refill.get(0).name, REFILL_DESC, false));
            method.maxStack = Math.max(7, method.maxStack + 2);
            return true;
        }
        return false;
    }

    private static AbstractInsnNode previousOpcode(AbstractInsnNode node) {
        return opcode(node, false);
    }

    private static AbstractInsnNode nextOpcode(AbstractInsnNode node) {
        return opcode(node, true);
    }

    private static AbstractInsnNode opcode(AbstractInsnNode node, boolean forward) {
        if (node == null) return null;
        do { node = forward ? node.getNext() : node.getPrevious(); }
        while (node != null && node.getOpcode() < 0);
        return node;
    }

    private static boolean variable(AbstractInsnNode node, int opcode, int slot) {
        return node instanceof VarInsnNode var && var.getOpcode() == opcode && var.var == slot;
    }
}
