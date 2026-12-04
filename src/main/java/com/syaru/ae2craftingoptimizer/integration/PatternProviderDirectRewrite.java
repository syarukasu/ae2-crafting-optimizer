package com.syaru.ae2craftingoptimizer.integration;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

/** Adds a continuation at the native external-provider admission and emission boundary. */
public final class PatternProviderDirectRewrite implements Opcodes {
    private static final String PROVIDER = "appeng/helpers/patternprovider/PatternProviderLogic";
    private static final String ADVANCED = "net/pedroksl/advanced_ae/common/logic/AdvPatternProviderLogic";
    private static final String TARGET = "appeng/helpers/patternprovider/PatternProviderTarget";
    private static final String PATTERN = "appeng/api/crafting/IPatternDetails";
    private static final String INPUTS = "[Lappeng/api/stacks/KeyCounter;";
    private static final String SINK = "L" + PATTERN + "$PatternInputSink;";
    private static final String BRIDGE = "com/syaru/ae2craftingoptimizer/mekanism/MekanismDirectIngress";

    private PatternProviderDirectRewrite() {}

    public static boolean apply(ClassNode owner) {
        String provider = owner.name;
        if (!provider.equals(PROVIDER) && !provider.equals(ADVANCED)) return false;
        var method = owner.methods.stream().filter(m -> m.name.equals("pushPattern")
                && m.desc.equals("(L" + PATTERN + ";" + INPUTS + ")Z")).findFirst().orElse(null);
        if (method == null) return false;

        MethodInsnNode admission = null;
        for (var instruction : method.instructions) {
            if (call(instruction, provider, "adapterAcceptsAll", "(L" + TARGET + ";" + INPUTS + ")Z")) {
                if (admission != null) return false;
                admission = (MethodInsnNode) instruction;
            }
        }
        if (admission == null || !(admission.getNext() instanceof JumpInsnNode rejected)
                || rejected.getOpcode() != IFEQ || !(admission.getPrevious() instanceof VarInsnNode inputs)
                || !loads(inputs, 2) || !(inputs.getPrevious() instanceof VarInsnNode target)
                || target.getOpcode() != ALOAD || !loads(target.getPrevious(), 0)) return false;

        var start = target.getPrevious();
        FrameNode frame = precedingFrame(start);
        var patternLoad = executableAfter(rejected);
        if (frame == null || !loads(patternLoad, 1) || !loads(patternLoad.getNext(), 2)
                || !loads(patternLoad.getNext().getNext(), 0)
                || !loads(patternLoad.getNext().getNext().getNext(), target.var)) return false;
        var factory = patternLoad.getNext().getNext().getNext().getNext();
        if (!(factory instanceof InvokeDynamicInsnNode indy)
                || !indy.name.equals("pushInput")
                || !indy.desc.equals("(L" + provider + ";L" + TARGET + ";)" + SINK)
                || !call(factory.getNext(), PATTERN, "pushInputsToExternalInventory", "(" + INPUTS + SINK + ")V")) {
            return false;
        }
        var emit = factory.getNext();
        var finish = executableAfter(emit);
        if (precedingFrame(finish) != null || !loads(finish, 0) || !loads(finish.getNext(), 1)
                || !call(finish.getNext().getNext(), provider, "onPushPatternSuccess", "(L" + PATTERN + ";)V")) {
            return false;
        }

        var original = new LabelNode();
        var sent = new LabelNode();
        var probe = new InsnList();
        probe.add(new VarInsnNode(ALOAD, 0));
        probe.add(new VarInsnNode(ALOAD, target.var));
        probe.add(new VarInsnNode(ALOAD, 1));
        probe.add(new VarInsnNode(ALOAD, 2));
        probe.add(new MethodInsnNode(INVOKESTATIC, BRIDGE, "dispatch",
                "(Ljava/lang/Object;L" + TARGET + ";L" + PATTERN + ";" + INPUTS + ")I", false));
        probe.add(new LookupSwitchInsnNode(original, new int[]{0, 1},
                new LabelNode[]{rejected.label, sent}));
        probe.add(original);
        probe.add(sameLocals(frame));
        method.instructions.insertBefore(start, probe);
        method.instructions.insert(emit, sameLocals(frame));
        method.instructions.insert(emit, sent);
        method.maxStack = Math.max(method.maxStack, 4);
        return true;
    }

    private static boolean call(AbstractInsnNode instruction, String owner, String name, String descriptor) {
        return instruction instanceof MethodInsnNode invoke && invoke.owner.equals(owner)
                && invoke.name.equals(name) && invoke.desc.equals(descriptor);
    }

    private static boolean loads(AbstractInsnNode instruction, int index) {
        return instruction instanceof VarInsnNode load && load.getOpcode() == ALOAD && load.var == index;
    }

    private static AbstractInsnNode executableAfter(AbstractInsnNode instruction) {
        var next = instruction.getNext();
        while (next != null && next.getOpcode() < 0) next = next.getNext();
        return next;
    }

    private static FrameNode precedingFrame(AbstractInsnNode instruction) {
        if (instruction == null) return null;
        for (var prev = instruction.getPrevious(); prev != null && prev.getOpcode() < 0; prev = prev.getPrevious()) {
            if (prev instanceof FrameNode frame) return frame;
        }
        return null;
    }

    private static FrameNode sameLocals(FrameNode frame) {
        return frame.type == F_NEW
                ? new FrameNode(F_NEW, frame.local.size(), frame.local.toArray(), 0, null)
                : new FrameNode(F_SAME, 0, null, 0, null);
    }
}
