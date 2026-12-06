package com.syaru.ae2craftingoptimizer.integration;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LineNumberNode;
import org.objectweb.asm.tree.MethodInsnNode;

/** Replaces the single AdvancedAE sorting expression in the audited Crazy overwrite. */
public final class CraftingResultCpuOrderRewrite {
    private static final String ADVANCED_CLUSTER = "net/pedroksl/advanced_ae/common/cluster/AdvCraftingCPUCluster";
    private static final String STREAM = "java/util/stream/Stream";
    private static final String ORDER = "com/syaru/ae2craftingoptimizer/integration/CraftingResultCpuOrder";

    private CraftingResultCpuOrderRewrite() {}

    public static boolean apply(ClassNode target) {
        for (var method : target.methods) {
            if (!method.name.equals("insertIntoCpus")
                    || !method.desc.equals("(Lappeng/api/stacks/AEKey;JLappeng/api/config/Actionable;)J")) continue;

            AbstractInsnNode active = null;
            for (var instruction : method.instructions) {
                if (matches(instruction, Opcodes.INVOKEVIRTUAL, ADVANCED_CLUSTER, "getActiveCPUs", "()Ljava/util/List;")) {
                    if (active != null) return false;
                    active = instruction;
                }
            }
            if (active == null) return false;
            var stream = nextInstruction(active);
            if (!matches(stream, Opcodes.INVOKEINTERFACE, "java/util/List", "stream", "()Ljava/util/stream/Stream;")) {
                return false;
            }
            var comparator = nextInstruction(stream);
            if (comparator == null || comparator.getOpcode() != Opcodes.ALOAD) return false;
            var sort = nextInstruction(comparator);
            if (!matches(sort, Opcodes.INVOKEINTERFACE, STREAM, "sorted",
                    "(Ljava/util/Comparator;)Ljava/util/stream/Stream;")) return false;
            var collect = nextInstruction(sort);
            if (!matches(collect, Opcodes.INVOKEINTERFACE, STREAM, "toList", "()Ljava/util/List;")) return false;
            var store = nextInstruction(collect);
            if (store == null || store.getOpcode() != Opcodes.ASTORE) return false;

            method.instructions.insertBefore(active, new InsnNode(Opcodes.DUP));
            method.instructions.remove(stream);
            method.instructions.remove(sort);
            method.instructions.set(collect, new MethodInsnNode(Opcodes.INVOKESTATIC, ORDER, "sortActiveCpus",
                    "(Ljava/lang/Object;Ljava/util/List;Ljava/util/Comparator;)Ljava/util/List;", false));
            method.maxStack = Math.max(method.maxStack, 3);
            return true;
        }
        return false;
    }

    private static AbstractInsnNode nextInstruction(AbstractInsnNode instruction) {
        var next = instruction.getNext();
        while (next instanceof LabelNode || next instanceof LineNumberNode) next = next.getNext();
        return next;
    }

    private static boolean matches(AbstractInsnNode instruction, int opcode, String owner, String name, String desc) {
        return instruction instanceof MethodInsnNode invoke && invoke.getOpcode() == opcode
                && invoke.owner.equals(owner) && invoke.name.equals(name) && invoke.desc.equals(desc);
    }
}
