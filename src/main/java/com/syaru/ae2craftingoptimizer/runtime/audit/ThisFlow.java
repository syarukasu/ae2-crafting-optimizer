package com.syaru.ae2craftingoptimizer.runtime.audit;

import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;
import java.util.Set;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.BasicInterpreter;
import org.objectweb.asm.tree.analysis.BasicValue;
import org.objectweb.asm.tree.analysis.Frame;

/**
 * Follows {@code this} through a method: through casts and through the variables a compiler puts it into ({@code this
 * instanceof Flagged flagged && flagged.on()}). Where two ways meet and only one of them has it, it is not {@code this}.
 */
final class ThisFlow extends BasicInterpreter {
    /** Equal to no other value: a type no code names. */
    private static final BasicValue THIS = new BasicValue(Type.getObjectType("aco/This"));

    private ThisFlow() {
        super(Opcodes.ASM9);
    }

    /** The calls and field reads of {@code method}, a method of {@code owner}, that are made on {@code this} whichever way is taken. */
    static Set<AbstractInsnNode> uses(String owner, MethodNode method) {
        Set<AbstractInsnNode> uses = new ReferenceOpenHashSet<>();
        try {
            Frame<BasicValue>[] frames = new Analyzer<>(new ThisFlow()).analyze(owner, method);
            for (int i = 0; i < frames.length; i++) {
                AbstractInsnNode insn = method.instructions.get(i);
                int depth = depth(insn);
                if (depth >= 0 && frames[i] != null && frames[i].getStack(frames[i].getStackSize() - 1 - depth) == THIS) {
                    uses.add(insn);
                }
            }
            return uses;
        } catch (AnalyzerException unread) {
            return Set.of();
        }
    }

    /** How deep in the stack lies what {@code insn} is made on; -1 for anything but a call on an object or a field read. */
    private static int depth(AbstractInsnNode insn) {
        if (insn instanceof MethodInsnNode call && call.getOpcode() != Opcodes.INVOKESTATIC) {
            return Type.getArgumentTypes(call.desc).length;
        }
        return insn.getOpcode() == Opcodes.GETFIELD ? 0 : -1;
    }

    @Override
    public BasicValue newParameterValue(boolean ofObject, int local, Type type) {
        return ofObject && local == 0 ? THIS : super.newParameterValue(ofObject, local, type);
    }

    @Override
    public BasicValue unaryOperation(AbstractInsnNode insn, BasicValue value) throws AnalyzerException {
        return value == THIS && insn.getOpcode() == Opcodes.CHECKCAST ? THIS : super.unaryOperation(insn, value);
    }
}