package com.syaru.ae2craftingoptimizer.integration;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

/** Observes the ordinary delegation after the installed handoff has selected its branch. */
public final class AdvancedAeProviderTraceRewrite {
    private static final String CPU = "net/pedroksl/advanced_ae/common/logic/AdvCraftingCPULogic";
    private static final String PROVIDER = "appeng/api/networking/crafting/ICraftingProvider";
    private static final String TRACE = "com/syaru/ae2craftingoptimizer/diagnostics/ProviderTransferTrace";
    private static final String ARGUMENTS = "Lappeng/api/crafting/IPatternDetails;[Lappeng/api/stacks/KeyCounter;";
    private static final String LINK = "Lappeng/api/networking/crafting/ICraftingLink;";
    private static final String PUSH = "(" + ARGUMENTS + ")Z";
    private static final String HANDOFF = "(L" + PROVIDER + ";" + ARGUMENTS + ")Z";
    private static final String TASK_PROGRESS = "net/pedroksl/advanced_ae/common/logic/ExecutingCraftingJob$TaskProgress";

    private AdvancedAeProviderTraceRewrite() {}

    public static boolean apply(ClassNode target) {
        if (!CPU.equals(target.name)) return false;
        MethodNode handoff = null;
        for (var method : target.methods) {
            if (!method.name.endsWith("$machines$push") || !HANDOFF.equals(method.desc)) continue;
            if (handoff != null || (method.access & Opcodes.ACC_STATIC) != 0) return false;
            handoff = method;
        }
        if (handoff == null) return false;

        MethodInsnNode delegation = null;
        for (var instruction : handoff.instructions) {
            if (!(instruction instanceof MethodInsnNode call) || call.getOpcode() != Opcodes.INVOKEINTERFACE
                    || !PROVIDER.equals(call.owner) || !"pushPattern".equals(call.name) || !PUSH.equals(call.desc)
                    || !ordinaryBranch(call)) continue;
            if (delegation != null) return false;
            delegation = call;
        }
        if (delegation == null) return false;

        var context = new InsnList();
        context.add(new VarInsnNode(Opcodes.ALOAD, 0));
        context.add(new VarInsnNode(Opcodes.ALOAD, 0));
        context.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, CPU, "getLastLink", "()" + LINK, false));
        handoff.instructions.insertBefore(delegation, context);
        handoff.instructions.set(delegation, new MethodInsnNode(Opcodes.INVOKESTATIC, TRACE, "observePush",
                "(L" + PROVIDER + ";" + ARGUMENTS + "Ljava/lang/Object;" + LINK + ")Z", false));
        handoff.maxStack = Math.max(handoff.maxStack, 5);
        return true;
    }

    public static boolean observeAccounting(ClassNode target) {
        if (!CPU.equals(target.name)) return false;
        for (var method : target.methods) {
            if (!method.name.equals("executeCrafting") || !method.desc.equals("(ILappeng/me/service/CraftingService;"
                    + "Lappeng/api/networking/energy/IEnergyService;Lnet/minecraft/world/level/Level;)I")) continue;
            FieldInsnNode write = null;
            for (var instruction : method.instructions) {
                if (!(instruction instanceof FieldInsnNode field) || field.getOpcode() != Opcodes.PUTFIELD
                        || !field.owner.equals(TASK_PROGRESS) || !field.name.equals("value") || !field.desc.equals("J")) continue;
                if (write != null) return false;
                write = field;
            }
            if (write == null) return false;
            var trace = new InsnList();
            // At this point the native execution has published the expected outputs. Preserve the
            // object and long on the stack for the original task debit.
            trace.add(new InsnNode(Opcodes.DUP2));
            trace.add(new VarInsnNode(Opcodes.ALOAD, 0));
            trace.add(new MethodInsnNode(Opcodes.INVOKESTATIC, TRACE, "account", "(JLjava/lang/Object;)V", false));
            method.instructions.insertBefore(write, trace);
            method.maxStack += 3;
            return true;
        }
        return false;
    }

    private static boolean ordinaryBranch(MethodInsnNode call) {
        var inputs = previousOpcode(call);
        var pattern = previousOpcode(inputs);
        var provider = previousOpcode(pattern);
        var next = call.getNext();
        while (next != null && next.getOpcode() < 0) next = next.getNext();
        return load(provider, 1) && load(pattern, 2) && load(inputs, 3)
                && next != null && next.getOpcode() == Opcodes.IRETURN;
    }

    private static AbstractInsnNode previousOpcode(AbstractInsnNode instruction) {
        if (instruction == null) return null;
        var previous = instruction.getPrevious();
        while (previous != null && previous.getOpcode() < 0) previous = previous.getPrevious();
        return previous;
    }

    private static boolean load(AbstractInsnNode instruction, int slot) {
        return instruction instanceof VarInsnNode variable && variable.getOpcode() == Opcodes.ALOAD
                && variable.var == slot;
    }
}
