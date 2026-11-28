package com.syaru.ae2craftingoptimizer.integration;

import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

/** Leaves blocking, target rotation, queued remainders and success accounting in AE2. */
public final class PatternProviderReceiptRewrite implements Opcodes {
    private static final String LOGIC = "appeng/helpers/patternprovider/PatternProviderLogic";
    private static final String TARGET = "Lappeng/helpers/patternprovider/PatternProviderTarget;";
    private static final String INPUTS = "[Lappeng/api/stacks/KeyCounter;";
    private static final String DETAILS = "appeng/api/crafting/IPatternDetails";
    private static final String SINK = "L" + DETAILS + "$PatternInputSink;";
    private static final String BRIDGE = "(" + TARGET + INPUTS + "L" + DETAILS + ";" + SINK + ")Z";

    private PatternProviderReceiptRewrite() {}

    public static boolean apply(ClassNode owner) {
        if (!owner.name.equals(LOGIC) || owner.methods.stream().noneMatch(method ->
                method.name.equals("aco$receiveOffer") && method.desc.equals(BRIDGE))) return false;
        var push = owner.methods.stream().filter(method -> method.name.equals("pushPattern")
                && method.desc.equals("(L" + DETAILS + ";" + INPUTS + ")Z")).findFirst().orElse(null);
        if (push == null) return false;
        MethodInsnNode adapter = null;
        for (var instruction : push.instructions) {
            if (instruction instanceof MethodInsnNode call && call.owner.equals(LOGIC)
                    && call.name.equals("adapterAcceptsAll") && call.desc.equals("(" + TARGET + INPUTS + ")Z")) {
                if (adapter != null) return false;
                adapter = call;
            }
        }
        if (adapter == null || !(previous(adapter) instanceof VarInsnNode inputs)
                || inputs.getOpcode() != ALOAD || inputs.var != 2
                || !(previous(inputs) instanceof VarInsnNode target) || target.getOpcode() != ALOAD
                || !load(previous(target), 0)) return false;
        var branch = next(adapter);
        var pattern = next(branch);
        var payload = next(pattern);
        var sender = next(payload);
        var receiver = next(sender);
        var sink = next(receiver);
        var emit = next(sink);
        if (!(branch instanceof JumpInsnNode rejected) || rejected.getOpcode() != IFEQ
                || !load(pattern, 1) || !load(payload, 2) || !load(sender, 0) || !load(receiver, target.var)
                || !(sink instanceof InvokeDynamicInsnNode maker)
                || !maker.desc.equals("(L" + LOGIC + ";" + TARGET + ")" + SINK)
                || maker.bsmArgs.length != 3 || !(maker.bsmArgs[1] instanceof Handle handle)
                || !handle.getOwner().equals(LOGIC) || !handle.getName().equals("lambda$pushPattern$2")
                || !(emit instanceof MethodInsnNode transport) || !transport.owner.equals(DETAILS)
                || !transport.name.equals("pushInputsToExternalInventory")
                || !transport.desc.equals("(" + INPUTS + SINK + ")V")) return false;
        for (var insn = adapter.getNext(); insn != emit; insn = insn.getNext()) {
            if (insn instanceof FrameNode) return false;
        }
        var handoff = new InsnList();
        handoff.add(pattern.clone(null));
        handoff.add(sender.clone(null));
        handoff.add(receiver.clone(null));
        handoff.add(sink.clone(null));
        handoff.add(new MethodInsnNode(INVOKEVIRTUAL, LOGIC, "aco$receiveOffer", BRIDGE, false));
        push.instructions.insertBefore(adapter, handoff);
        for (var insn : new AbstractInsnNode[] {adapter, pattern, payload, sender, receiver, sink, emit}) {
            push.instructions.remove(insn);
        }
        push.maxStack = Math.max(push.maxStack, 6);
        return true;
    }

    private static boolean load(AbstractInsnNode node, int local) {
        return node instanceof VarInsnNode var && var.getOpcode() == ALOAD && var.var == local;
    }

    private static AbstractInsnNode next(AbstractInsnNode node) {
        do { node = node == null ? null : node.getNext(); } while (node != null && node.getOpcode() < 0);
        return node;
    }

    private static AbstractInsnNode previous(AbstractInsnNode node) {
        do { node = node == null ? null : node.getPrevious(); } while (node != null && node.getOpcode() < 0);
        return node;
    }
}
