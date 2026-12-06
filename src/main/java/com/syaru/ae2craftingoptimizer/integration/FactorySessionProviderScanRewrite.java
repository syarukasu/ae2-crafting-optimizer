package com.syaru.ae2craftingoptimizer.integration;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

/** Changes the iterator at the installed Machines handoff, after the native recovery bookkeeping. */
public final class FactorySessionProviderScanRewrite {
    private static final String LOGIC = "net/pedroksl/advanced_ae/common/logic/AdvCraftingCPULogic";
    private static final String SERVICE = "appeng/me/service/CraftingService";
    private static final String FACTORY = "com/syaru/ae2machines/runtime/FactorySession";
    private static final String HANDOFF_DESC = "(Lappeng/api/crafting/IPatternDetails;Lappeng/crafting/inv/ICraftingInventory;"
            + "Lnet/minecraft/world/level/Level;Lappeng/api/stacks/KeyCounter;Lappeng/api/stacks/KeyCounter;"
            + "Lcom/llamalad7/mixinextras/injector/wrapoperation/Operation;ILappeng/me/service/CraftingService;"
            + "Lappeng/api/networking/energy/IEnergyService;Lnet/minecraft/world/level/Level;)[Lappeng/api/stacks/KeyCounter;";

    private FactorySessionProviderScanRewrite() {}

    public static boolean apply(ClassNode target) {
        if (!target.name.equals(LOGIC)) return false;
        MethodNode handoff = null;
        for (var method : target.methods) {
            if (method.name.endsWith("$machines$inputs") && method.desc.equals(HANDOFF_DESC)) {
                if (handoff != null) return false;
                handoff = method;
            }
        }
        if (handoff == null) return false;

        MethodInsnNode iterator = null;
        int factoryTests = 0;
        for (var instruction : handoff.instructions) {
            if (instruction instanceof TypeInsnNode test && test.getOpcode() == Opcodes.INSTANCEOF
                    && test.desc.equals(FACTORY)) ++factoryTests;
            if (!(instruction instanceof MethodInsnNode call) || call.getOpcode() != Opcodes.INVOKEVIRTUAL
                    || !call.owner.equals(SERVICE) || !call.name.equals("getProviders")
                    || !call.desc.equals("(Lappeng/api/crafting/IPatternDetails;)Ljava/lang/Iterable;")) continue;
            var next = nextInstruction(call);
            if (!(next instanceof MethodInsnNode iter) || iter.getOpcode() != Opcodes.INVOKEINTERFACE
                    || !iter.owner.equals("java/lang/Iterable") || !iter.name.equals("iterator")
                    || !iter.desc.equals("()Ljava/util/Iterator;") || iterator != null) return false;
            iterator = iter;
        }
        if (iterator == null || factoryTests != 1 || !hasTypeOnlyRejectionLoop(iterator)) return false;
        handoff.instructions.set(iterator, new MethodInsnNode(Opcodes.INVOKESTATIC,
                "com/syaru/ae2craftingoptimizer/integration/FactorySessionProviderScan", "iterator",
                "(Ljava/lang/Iterable;)Ljava/util/Iterator;", false));
        return true;
    }

    private static boolean hasTypeOnlyRejectionLoop(MethodInsnNode iterator) {
        if (!(nextInstruction(iterator) instanceof VarInsnNode cursor) || cursor.getOpcode() != Opcodes.ASTORE) {
            return false;
        }
        var loopStart = nextInstruction(cursor);
        if (!loads(loopStart, cursor.var)) return false;
        var hasNext = nextInstruction(loopStart);
        if (!iteratorCall(hasNext, "hasNext", "()Z")
                || !(nextInstruction(hasNext) instanceof JumpInsnNode end) || end.getOpcode() != Opcodes.IFEQ) {
            return false;
        }
        var loadNext = nextInstruction(end);
        if (!loads(loadNext, cursor.var)) return false;
        var next = nextInstruction(loadNext);
        if (!iteratorCall(next, "next", "()Ljava/lang/Object;")
                || !(nextInstruction(next) instanceof TypeInsnNode cast) || cast.getOpcode() != Opcodes.CHECKCAST
                || !cast.desc.equals("appeng/api/networking/crafting/ICraftingProvider")
                || !(nextInstruction(cast) instanceof VarInsnNode provider) || provider.getOpcode() != Opcodes.ASTORE) {
            return false;
        }
        var loadProvider = nextInstruction(provider);
        if (!loads(loadProvider, provider.var)
                || !(nextInstruction(loadProvider) instanceof TypeInsnNode factory) || factory.getOpcode() != Opcodes.INSTANCEOF
                || !factory.desc.equals(FACTORY)
                || !(nextInstruction(factory) instanceof JumpInsnNode reject) || reject.getOpcode() != Opcodes.IFEQ) {
            return false;
        }
        return nextInstruction(reject.label) instanceof JumpInsnNode repeat && repeat.getOpcode() == Opcodes.GOTO
                && nextInstruction(repeat.label) == loopStart;
    }

    private static boolean loads(AbstractInsnNode instruction, int index) {
        return instruction instanceof VarInsnNode var && var.getOpcode() == Opcodes.ALOAD && var.var == index;
    }

    private static boolean iteratorCall(AbstractInsnNode instruction, String name, String descriptor) {
        return instruction instanceof MethodInsnNode call && call.getOpcode() == Opcodes.INVOKEINTERFACE
                && call.owner.equals("java/util/Iterator") && call.name.equals(name) && call.desc.equals(descriptor);
    }

    private static AbstractInsnNode nextInstruction(AbstractInsnNode instruction) {
        var next = instruction.getNext();
        while (next != null && next.getOpcode() < 0) next = next.getNext();
        return next;
    }
}
