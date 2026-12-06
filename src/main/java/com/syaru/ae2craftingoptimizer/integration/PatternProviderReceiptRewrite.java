package com.syaru.ae2craftingoptimizer.integration;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;

/** Preserve the installed adapter admission rules; replace only its native per-key simulation. */
public final class PatternProviderReceiptRewrite implements Opcodes {
    private static final String LOGIC = "appeng/helpers/patternprovider/PatternProviderLogic";
    private static final String TARGET = "appeng/helpers/patternprovider/PatternProviderTarget";
    private static final String MODE = "appeng/api/config/Actionable";
    private static final String ARGS = "Lappeng/api/stacks/AEKey;JL" + MODE + ";";
    private static final String RECEIPT = "com/syaru/ae2craftingoptimizer/mekanism/MekanismPatternReceipt";

    private PatternProviderReceiptRewrite() {}

    public static boolean apply(ClassNode owner) {
        if (!owner.name.equals(LOGIC)) return false;
        var adapter = owner.methods.stream().filter(method -> method.name.equals("adapterAcceptsAll")
                && method.desc.equals("(L" + TARGET + ";[Lappeng/api/stacks/KeyCounter;)Z")).findFirst().orElse(null);
        if (adapter == null) return false;
        MethodInsnNode probe = null;
        for (var insn : adapter.instructions) {
            if (!(insn instanceof MethodInsnNode call) || call.getOpcode() != INVOKEINTERFACE || !call.itf
                    || !call.owner.equals(TARGET) || !call.name.equals("insert") || !call.desc.equals("(" + ARGS + ")J")) {
                continue;
            }
            AbstractInsnNode mode = call.getPrevious();
            while (mode != null && mode.getOpcode() < 0) mode = mode.getPrevious();
            if (probe != null || !(mode instanceof FieldInsnNode field) || field.getOpcode() != GETSTATIC
                    || !field.owner.equals(MODE) || !field.name.equals("SIMULATE") || !field.desc.equals("L" + MODE + ";")) {
                return false;
            }
            probe = call;
        }
        if (probe == null) return false;
        adapter.instructions.set(probe, new MethodInsnNode(INVOKESTATIC, RECEIPT, "probe",
                "(L" + TARGET + ";" + ARGS + ")J", false));
        return true;
    }
}
