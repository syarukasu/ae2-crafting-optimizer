package com.syaru.ae2craftingoptimizer.runtime.audit;

import it.unimi.dsi.fastutil.ints.IntSet;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.List;
import java.util.Set;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LookupSwitchInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TableSwitchInsnNode;

/**
 * When a hook of another mod on a provider's push does nothing, read from its code, whatever mod it is of. Most begin with a
 * question ({@code if (!enabled) return;}): followed from its start with every such question answered no, the hook returns
 * before it does anything. The questions are kept and asked again before a push. A hook that does anything else first is one
 * that acts ({@link #of} gives null).
 */
final class HookGuards {
    private static final String CALLBACK = "org/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable";
    private static final int DEEP = 3;
    /** Besides constants and local variables: what moves a value or goes on elsewhere. */
    private static final IntSet MOVES = IntSet.of(Opcodes.INSTANCEOF, Opcodes.CHECKCAST, Opcodes.GETFIELD, Opcodes.POP, Opcodes.GOTO);
    private final ClassNode mixin;
    private final Class<?> provider;
    private final List<Question> questions = new ObjectArrayList<>();
    /** What the methods read so far call on, or read of, the provider itself. */
    private final Set<AbstractInsnNode> onProvider = new ReferenceOpenHashSet<>();

    private HookGuards(ClassNode mixin, Class<?> provider) {
        this.mixin = mixin;
        this.provider = provider;
    }

    /** One thing that must be answered no for a hook to do nothing: of the provider, or of a static flag. */
    record Question(MethodHandle handle, boolean ofProvider) {
        boolean no(Object provider) {
            try {
                return !(ofProvider ? (boolean) handle.invoke(provider) : (boolean) handle.invoke());
            } catch (Throwable unanswered) {
                return false;
            }
        }
    }

    /**
     * The questions of the hooks of {@code mixin} on the methods {@code guarded} of {@code provider}; null when one acts whatever
     * it is told.
     */
    static List<Question> of(ClassNode mixin, Set<String> guarded, Class<?> provider) {
        HookGuards guards = new HookGuards(mixin, provider);
        for (MethodNode method : mixin.methods) {
            if (MixinTouch.hooks(method, guarded) && !(MixinTouch.injected(method) && guards.quiet(method, 0))) {
                return null;
            }
        }
        return guards.questions;
    }

    private boolean quiet(MethodNode method, int depth) {
        onProvider.addAll(ThisFlow.uses(mixin.name, method));
        return method.instructions.size() > 0 && quiet(method, method.instructions.getFirst(), new ReferenceOpenHashSet<>(), depth);
    }

    /** Whether every way from {@code from} on, each question answered no, comes to a plain return with nothing done. */
    private boolean quiet(MethodNode method, AbstractInsnNode from, Set<AbstractInsnNode> seen, int depth) {
        AbstractInsnNode insn = from;
        while (insn != null && seen.add(insn)) {
            if (insn.getOpcode() == Opcodes.RETURN) {
                return true;
            }
            if (insn instanceof JumpInsnNode jump && jump.getOpcode() != Opcodes.GOTO) {
                return branches(method, jump, seen, depth);
            }
            if (!harmless(insn, depth)) {
                return false;
            }
            insn = next(insn);
        }
        return insn != null;
    }

    private static AbstractInsnNode next(AbstractInsnNode insn) {
        return insn instanceof JumpInsnNode jump ? jump.label : insn.getNext();
    }

    /** A jump on an answer: after a question, the way of a no; after anything else that was only looked at, both ways. */
    private boolean branches(MethodNode method, JumpInsnNode jump, Set<AbstractInsnNode> seen, int depth) {
        AbstractInsnNode asked = before(jump);
        boolean onFlag = jump.getOpcode() == Opcodes.IFEQ || jump.getOpcode() == Opcodes.IFNE;
        Question question = onFlag ? question(asked) : null;
        if (question != null) {
            questions.add(question);
            return quiet(method, jump.getOpcode() == Opcodes.IFEQ ? jump.label : jump.getNext(), seen, depth);
        }
        return quiet(method, jump.label, seen, depth) && quiet(method, jump.getNext(), seen, depth);
    }

    /** The instruction that always runs just before {@code insn}; null where a jump may come in between. */
    private static AbstractInsnNode before(AbstractInsnNode insn) {
        AbstractInsnNode last = insn.getPrevious();
        while (last != null && last.getOpcode() < 0) {
            if (last instanceof LabelNode label && jumpedTo(label)) {
                return null;
            }
            last = last.getPrevious();
        }
        return last;
    }

    private static boolean jumpedTo(LabelNode label) {
        AbstractInsnNode at = label;
        while (at.getPrevious() != null) {
            at = at.getPrevious();
        }
        boolean found = false;
        for (; at != null && !found; at = at.getNext()) {
            found = at instanceof JumpInsnNode jump && jump.label == label || at instanceof TableSwitchInsnNode
                    || at instanceof LookupSwitchInsnNode;
        }
        return found;
    }

    private static boolean moves(int opcode) {
        return opcode <= Opcodes.DCONST_1 || within(opcode, Opcodes.ILOAD, Opcodes.ALOAD)
                || within(opcode, Opcodes.ISTORE, Opcodes.ASTORE) || MOVES.contains(opcode);
    }

    private static boolean within(int opcode, int from, int to) {
        return opcode >= from && opcode <= to;
    }

    private boolean harmless(AbstractInsnNode insn, int depth) {
        if (moves(insn.getOpcode())) {
            return true;
        }
        if (insn instanceof FieldInsnNode field && field.getOpcode() == Opcodes.PUTSTATIC) {
            return settles(field);
        }
        return insn instanceof MethodInsnNode call && (looks(call) || question(call) != null || ownStep(call, depth));
    }

    /** What only looks at the push: its result so far, or whether the provider blocks, which it does not in a batch. */
    private boolean looks(MethodInsnNode call) {
        return call.owner.equals(CALLBACK) && call.name.startsWith("getReturnValue")
                || call.name.equals("booleanValue") && call.owner.equals("java/lang/Boolean")
                || blocking(call);
    }

    private boolean blocking(MethodInsnNode call) {
        return call.name.equals("isBlocking") && call.desc.equals("()Z") && onProvider.contains(call);
    }

    /**
     * A flag told whether the provider blocks, or taken back: outside blocking mode it is set to no, which changes nothing
     * where it says no already.
     */
    private boolean settles(FieldInsnNode field) {
        AbstractInsnNode value = before(field);
        boolean no = value != null && value.getOpcode() == Opcodes.ICONST_0
                || value instanceof MethodInsnNode call && blocking(call);
        Question set = no && field.desc.equals("Z") ? flag(field) : null;
        if (set != null) {
            questions.add(set);
        }
        return set != null;
    }

    /** A method of the mixin's own that is itself quiet. */
    private boolean ownStep(MethodInsnNode call, int depth) {
        if (!onProvider.contains(call) || !call.owner.equals(mixin.name) || !call.desc.endsWith(")V") || depth >= DEEP) {
            return false;
        }
        for (MethodNode method : mixin.methods) {
            if (method.name.equals(call.name) && method.desc.equals(call.desc)) {
                return quiet(method, depth + 1);
            }
        }
        return false;
    }

    /** The question {@code insn} asks of the provider: a getter of an interface it has, or the field behind one. */
    private Question question(AbstractInsnNode insn) {
        if (insn instanceof FieldInsnNode field && field.desc.equals("Z") && field.owner.equals(mixin.name)) {
            return field.getOpcode() == Opcodes.GETFIELD && onProvider.contains(field) ? behind(field) : null;
        }
        return insn instanceof MethodInsnNode call && call.desc.equals("()Z") ? answer(call) : null;
    }

    private Question answer(MethodInsnNode call) {
        boolean asks = call.getOpcode() == Opcodes.INVOKEINTERFACE && onProvider.contains(call) && !acts(call);
        return asks ? getter(call.owner, call.name) : null;
    }
    private Question behind(FieldInsnNode field) {
        for (MethodNode method : mixin.methods) {
            FieldInsnNode read = method.desc.equals("()Z") ? handsOut(method) : null;
            if (read != null && read.name.equals(field.name)) {
                return getter(method.name);
            }
        }
        return null;
    }

    /** Whether the mixin's own method behind {@code call} does more than hand out a field: asked before each push, it would act. */
    private boolean acts(MethodInsnNode call) {
        for (MethodNode method : mixin.methods) {
            if (method.name.equals(call.name) && method.desc.equals(call.desc)) {
                return handsOut(method) == null;
            }
        }
        return false;
    }

    /** The field of its own {@code method} hands out and does nothing else, or null. */
    private static FieldInsnNode handsOut(MethodNode method) {
        List<AbstractInsnNode> code = new ObjectArrayList<>();
        for (AbstractInsnNode insn : method.instructions) {
            if (insn.getOpcode() >= 0) {
                code.add(insn);
            }
        }
        return code.size() == 3 && code.get(1) instanceof FieldInsnNode read && read.getOpcode() == Opcodes.GETFIELD
                && code.get(2).getOpcode() == Opcodes.IRETURN ? read : null;
    }
    private Question getter(String name) {
        for (String face : mixin.interfaces) {
            Question found = getter(face, name);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** The getter {@code name} of the interface {@code owner}; null unless the provider has that interface. */
    private Question getter(String owner, String name) {
        try {
            Class<?> face = Class.forName(owner.replace('/', '.'), false, HookGuards.class.getClassLoader());
            if (!mixin.interfaces.contains(owner) && !face.isAssignableFrom(provider)) {
                return null;
            }
            MethodHandle handle = MethodHandles.publicLookup().findVirtual(face, name, MethodType.methodType(boolean.class));
            return new Question(handle.asType(MethodType.methodType(boolean.class, Object.class)), true);
        } catch (ReflectiveOperationException | LinkageError unknown) {
            return null;
        }
    }

    private static Question flag(FieldInsnNode field) {
        try {
            Class<?> owner = Class.forName(Type.getObjectType(field.owner).getClassName(), false, HookGuards.class.getClassLoader());
            return new Question(MethodHandles.publicLookup().findStaticGetter(owner, field.name, boolean.class), false);
        } catch (ReflectiveOperationException | LinkageError unknown) {
            return null;
        }
    }
}
