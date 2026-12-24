package com.syaru.ae2craftingoptimizer.live;

import java.io.IOException;
import java.io.InputStream;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

/** AE2's CPU logic with the button AE2-UELM adds: {@code setJobSuspended} keeps its tick from pushing for its job. */
final class PauseButton {
    static final String LOGIC = "appeng/crafting/execution/CraftingCpuLogic";
    private static final String JOB = "Lappeng/crafting/execution/ExecutingCraftingJob;";

    private PauseButton() {
    }

    static byte[] logic() throws IOException {
        ClassNode node = new ClassNode();
        try (InputStream file = ClassLoader.getSystemResourceAsStream(LOGIC + ".class")) {
            new ClassReader(file).accept(node, 0);
        }
        if (node.methods.stream().anyMatch(method -> "isJobSuspended".equals(method.name))) {
            throw new AssertionError("this AE2 has the button already");
        }
        node.fields.add(new FieldNode(Opcodes.ACC_PRIVATE, "suspended", JOB, null, null));
        node.methods.add(asked());
        node.methods.add(set());
        for (MethodNode method : node.methods) {
            if ("tickCraftingLogic".equals(method.name)) {
                method.instructions.insert(unlessSuspended());
            }
        }
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }

    /** {@code return job != null && suspended == job;}: the job suspended, as AE2-UELM keeps it in the job. */
    private static MethodNode asked() {
        MethodNode method = new MethodNode(Opcodes.ACC_PUBLIC, "isJobSuspended", "()Z", null, null);
        LabelNode none = new LabelNode();
        read(method.instructions, "job", JOB);
        method.instructions.add(new JumpInsnNode(Opcodes.IFNULL, none));
        read(method.instructions, "job", JOB);
        read(method.instructions, "suspended", JOB);
        method.instructions.add(new JumpInsnNode(Opcodes.IF_ACMPNE, none));
        method.instructions.add(new InsnNode(Opcodes.ICONST_1));
        method.instructions.add(new InsnNode(Opcodes.IRETURN));
        method.instructions.add(none);
        method.instructions.add(new FrameNode(Opcodes.F_SAME, 0, null, 0, null));
        method.instructions.add(new InsnNode(Opcodes.ICONST_0));
        method.instructions.add(new InsnNode(Opcodes.IRETURN));
        return method;
    }

    /** {@code suspended = on ? job : null;} */
    private static MethodNode set() {
        MethodNode method = new MethodNode(Opcodes.ACC_PUBLIC, "setJobSuspended", "(Z)V", null, null);
        LabelNode off = new LabelNode();
        InsnList code = method.instructions;
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(new InsnNode(Opcodes.ACONST_NULL));
        code.add(new FieldInsnNode(Opcodes.PUTFIELD, LOGIC, "suspended", JOB));
        code.add(new VarInsnNode(Opcodes.ILOAD, 1));
        code.add(new JumpInsnNode(Opcodes.IFEQ, off));
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        read(code, "job", JOB);
        code.add(new FieldInsnNode(Opcodes.PUTFIELD, LOGIC, "suspended", JOB));
        code.add(off);
        code.add(new FrameNode(Opcodes.F_SAME, 0, null, 0, null));
        code.add(new InsnNode(Opcodes.RETURN));
        return method;
    }

    private static InsnList unlessSuspended() {
        InsnList code = new InsnList();
        LabelNode on = new LabelNode();
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, LOGIC, "isJobSuspended", "()Z", false));
        code.add(new JumpInsnNode(Opcodes.IFEQ, on));
        code.add(new InsnNode(Opcodes.RETURN));
        code.add(on);
        code.add(new FrameNode(Opcodes.F_SAME, 0, null, 0, null));
        return code;
    }

    private static void read(InsnList code, String field, String desc) {
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(new FieldInsnNode(Opcodes.GETFIELD, LOGIC, field, desc));
    }
}
