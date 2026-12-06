package com.syaru.ae2craftingoptimizer.integration;

import static org.objectweb.asm.Opcodes.*;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.*;

/** Shares AE2's original commit, remainder, rollback and output instructions with a fixed native input. */
public final class OrderedSlotLoopRewrite {
    private static final String HELPER = "appeng/crafting/execution/CraftingCpuHelper";
    private static final String TEMPLATE = "appeng/crafting/execution/InputTemplate";
    private static final String ROWS = "com/syaru/ae2craftingoptimizer/optimization/OrderedProcessingSlots";
    private static final String SELECTION = "com/syaru/ae2craftingoptimizer/optimization/CraftingExecutionTemplates";
    private static final String OBSERVATIONS = "com/syaru/ae2craftingoptimizer/optimization/CraftingInputObservations";
    private static final String EXTRACTION = OBSERVATIONS + "$Extraction";
    private static final String CONTEXT = "L" + EXTRACTION + ";";
    private static final String PATTERN = "Lappeng/api/crafting/IPatternDetails;";
    private static final String INPUT = "Lappeng/api/crafting/IPatternDetails$IInput;";
    private static final String INV = "Lappeng/crafting/inv/ICraftingInventory;";
    private static final String LEVEL = "Lnet/minecraft/world/level/Level;";
    private static final String KEYS = "Lappeng/api/stacks/KeyCounter;";
    private static final String CPU_DESC = "(" + PATTERN + INV + LEVEL + KEYS + KEYS + ")[" + KEYS;
    private static final String QUERY_ARGS = "(" + INV + INPUT + LEVEL + PATTERN + INV + LEVEL + KEYS + KEYS + ")";
    private static final String QUERY_DESC = QUERY_ARGS + "Ljava/lang/Iterable;";
    private static final String SELECT_DESC = "(" + PATTERN + INV + LEVEL + "[" + INPUT + "I" + CONTEXT + ")Ljava/lang/Object;";
    private static final String OWNER = "com/syaru/ae2craftingoptimizer/mixin/CraftingCpuHelperExecutionMixin";
    private static final MethodNode EXPECTED_QUERY = originalQuery();
    private OrderedSlotLoopRewrite() {}

    private record Loop(AbstractInsnNode start, MethodInsnNode query, VarInsnNode loopHead,
                        AbstractInsnNode commit, LabelNode exhausted) {}

    public static boolean apply(ClassNode target) {
        if (!HELPER.equals(target.name)) return false;
        MethodNode method = target.methods.stream().filter(m -> m.name.equals("extractPatternInputs") && m.desc.equals(CPU_DESC))
                .findFirst().orElse(null);
        if (method == null) return false;
        Loop site = find(target, method);
        if (site == null) return false;
        // Expand a disposable copy to obtain exact local types (including another mixin's locals)
        // without loading game classes or replacing the Mixin-owned MethodNode.
        var writer = new ClassWriter(0);
        target.accept(writer);
        var expanded = new ClassNode();
        new ClassReader(writer.toByteArray()).accept(expanded, ClassReader.EXPAND_FRAMES);
        var copy = expanded.methods.stream().filter(m -> m.name.equals(method.name) && m.desc.equals(method.desc)).findFirst().orElseThrow();
        Loop mirror = find(expanded, copy);
        if (mirror == null) return false;
        FrameNode locals = previousFrame(mirror.loopHead);
        FrameNode originalFrame = previousFrame(site.loopHead);
        if (locals == null || originalFrame == null || locals.type != F_NEW || !locals.stack.isEmpty()
                || locals.local.stream().anyMatch(LabelNode.class::isInstance)
                || !preservesContextArguments(method)) return false;
        if (originalFrame.type != F_NEW && !normalizeFrames(method, copy)) return false;
        int extraction = bindExtraction(method, locals, originalFrame);

        LabelNode narrowSelection = new LabelNode(), selected = new LabelNode(), iterable = new LabelNode();
        LabelNode empty = new LabelNode(), commit = new LabelNode();
        var bridge = new InsnList();
        bridge.add(new InsnNode(ACONST_NULL));
        bridge.add(new VarInsnNode(ASTORE, 12));
        for (int arg : new int[]{0, 1, 2, 5}) bridge.add(new VarInsnNode(ALOAD, arg));
        bridge.add(new VarInsnNode(ILOAD, 8));
        bridge.add(new VarInsnNode(ALOAD, extraction));
        bridge.add(new MethodInsnNode(INVOKESTATIC, ROWS, "select", SELECT_DESC, false));
        bridge.add(new InsnNode(DUP));
        bridge.add(new JumpInsnNode(IFNONNULL, selected));
        bridge.add(narrowSelection);
        bridge.add(frame(locals, originalFrame, "java/lang/Object"));
        bridge.add(new InsnNode(POP));
        method.instructions.insertBefore(site.start, bridge);

        // The verified redirect either yields the same iterable or consumes an exact result
        // without allocating a SingleCandidate and its iterator.
        for (int arg = 4; arg >= 0; arg--) {
            method.instructions.remove(previousOpcode(site.query));
        }
        method.instructions.insertBefore(site.query, new VarInsnNode(ALOAD, extraction));
        var query = new MethodInsnNode(INVOKESTATIC, SELECTION, "selectForCpu",
                "(" + INV + INPUT + LEVEL + CONTEXT + ")Ljava/lang/Object;", false);
        method.instructions.set(site.query, query);
        var consume = new InsnList();
        consume.add(new InsnNode(DUP));
        consume.add(new TypeInsnNode(INSTANCEOF, "java/lang/Iterable"));
        consume.add(new JumpInsnNode(IFNE, iterable));
        consume.add(selected);
        consume.add(frame(locals, originalFrame, "java/lang/Object"));
        consume.add(new InsnNode(DUP));
        consume.add(new FieldInsnNode(GETSTATIC, ROWS, "EXHAUSTED", "Ljava/lang/Object;"));
        consume.add(new JumpInsnNode(IF_ACMPEQ, empty));
        consume.add(new TypeInsnNode(CHECKCAST, TEMPLATE));
        consume.add(new MethodInsnNode(INVOKESTATIC, "java/util/Collections", "emptyIterator", "()Ljava/util/Iterator;", false));
        consume.add(new VarInsnNode(ASTORE, 12));
        consume.add(new JumpInsnNode(GOTO, commit));
        consume.add(empty);
        consume.add(frame(locals, originalFrame, "java/lang/Object"));
        consume.add(new InsnNode(POP));
        consume.add(new JumpInsnNode(GOTO, site.exhausted));
        consume.add(iterable);
        consume.add(frame(locals, originalFrame, "java/lang/Object"));
        consume.add(new TypeInsnNode(CHECKCAST, "java/lang/Iterable"));
        method.instructions.insert(query, consume);

        var join = new InsnList();
        // A native candidate has already been produced when the iterable reaches this point.
        join.add(new InsnNode(DUP));
        join.add(new MethodInsnNode(INVOKESTATIC, ROWS, "observeNativeTemplate", "(L" + TEMPLATE + ";)V", false));
        join.add(commit);
        join.add(frame(locals, originalFrame, TEMPLATE));
        method.instructions.insertBefore(site.commit, join);
        method.maxStack = Math.max(method.maxStack, 6);
        return true;
    }

    private static boolean preservesContextArguments(MethodNode method) {
        for (var instruction : method.instructions) {
            if (instruction instanceof VarInsnNode var && (var.var == 0 || var.var == 1 || var.var == 3)
                    && instruction.getOpcode() >= ISTORE && instruction.getOpcode() <= ASTORE) return false;
        }
        return true;
    }

    private static int bindExtraction(MethodNode method, FrameNode locals, FrameNode originalFrame) {
        int index = method.maxLocals++;
        for (var instruction : method.instructions) {
            if (instruction instanceof FrameNode frame) appendExtraction(frame, index);
        }
        // Synthetic branch frames use the expanded mirror's local types.
        if (locals != originalFrame) appendExtraction(locals, index);
        var bind = new InsnList();
        bind.add(new VarInsnNode(ALOAD, 0));
        bind.add(new VarInsnNode(ALOAD, 1));
        bind.add(new VarInsnNode(ALOAD, 3));
        bind.add(new MethodInsnNode(INVOKESTATIC, OBSERVATIONS, "current", "(" + PATTERN + INV + KEYS + ")" + CONTEXT, false));
        bind.add(new VarInsnNode(ASTORE, index));
        method.instructions.insert(bind);
        return index;
    }

    private static void appendExtraction(FrameNode frame, int index) {
        if (frame.local == null) frame.local = new ArrayList<>();
        int slots = 0;
        for (var local : frame.local) slots += local == LONG || local == DOUBLE ? 2 : 1;
        while (slots++ < index) frame.local.add(TOP);
        frame.local.add(EXTRACTION);
    }

    private static FrameNode frame(FrameNode expanded, FrameNode original, String stackType) {
        return new FrameNode(original.type == F_NEW ? F_NEW : F_FULL, expanded.local.size(), expanded.local.toArray(),
                1, new Object[]{stackType});
    }

    private static boolean normalizeFrames(MethodNode original, MethodNode expanded) {
        var oldFrames = new ArrayList<FrameNode>();
        var newFrames = new ArrayList<FrameNode>();
        for (var instruction : original.instructions) if (instruction instanceof FrameNode f) oldFrames.add(f);
        for (var instruction : expanded.instructions) if (instruction instanceof FrameNode f) newFrames.add(f);
        if (oldFrames.size() != newFrames.size()) return false;
        for (var f : newFrames) {
            if (f.type != F_NEW || f.local.stream().anyMatch(LabelNode.class::isInstance)
                    || f.stack.stream().anyMatch(LabelNode.class::isInstance)) return false;
        }
        for (int i = 0; i < oldFrames.size(); i++) {
            var frame = oldFrames.get(i);
            frame.type = F_FULL;
            frame.local = new ArrayList<>(newFrames.get(i).local);
            frame.stack = new ArrayList<>(newFrames.get(i).stack);
        }
        return true;
    }

    private static FrameNode previousFrame(AbstractInsnNode n) {
        for (n = n.getPrevious(); n != null && n.getOpcode() < 0; n = n.getPrevious()) if (n instanceof FrameNode f) return f;
        return null;
    }

    private static Loop find(ClassNode target, MethodNode method) {
        List<AbstractInsnNode> ops = new ArrayList<>();
        for (var node : method.instructions) if (node.getOpcode() >= 0) ops.add(node);
        Loop result = null;
        for (int i = 11; i + 9 < ops.size(); i++) {
            if (!(ops.get(i) instanceof MethodInsnNode call) || call.getOpcode() != INVOKESTATIC || !call.owner.equals(HELPER)
                    || !call.desc.equals(QUERY_DESC) || !call.name.contains("aco$executionTemplates") || !ownQuery(target, call)) continue;
            // Only AE2's live loads and ACO's captured arguments may lie between multiplier, selection and first commit.
            int p = i - 10;
            if (!var(ops.get(p-1),LSTORE,10) || !var(ops.get(p),ALOAD,1) || !var(ops.get(p+1),ALOAD,5)
                    || !var(ops.get(p+2),ILOAD,8) || ops.get(p+3).getOpcode() != AALOAD || !var(ops.get(p+4),ALOAD,2)) return null;
            for (int arg=0; arg<5; arg++) if (!var(ops.get(p+5+arg), ALOAD, arg)) return null;
            if (!invoke(ops.get(i+1),"java/lang/Iterable","iterator","()Ljava/util/Iterator;") || !var(ops.get(i+2),ASTORE,12)
                    || !var(ops.get(i+3),ALOAD,12) || !invoke(ops.get(i+4),"java/util/Iterator","hasNext","()Z")
                    || !(ops.get(i+5) instanceof JumpInsnNode exhausted) || exhausted.getOpcode() != IFEQ
                    || !var(ops.get(i+6),ALOAD,12) || !invoke(ops.get(i+7),"java/util/Iterator","next","()Ljava/lang/Object;")
                    || !(ops.get(i+8) instanceof TypeInsnNode cast) || cast.getOpcode()!=CHECKCAST || !cast.desc.equals(TEMPLATE)
                    || !var(ops.get(i+9),ASTORE,13) || !var(next(exhausted.label),LLOAD,10)) return null;
            if (result != null) return null;
            result = new Loop(ops.get(p), call, (VarInsnNode) ops.get(i+3), ops.get(i+9), exhausted.label);
        }
        return result;
    }

    private static boolean ownQuery(ClassNode target, MethodInsnNode call) {
        for (var method : target.methods) {
            if (!method.name.equals(call.name) || !method.desc.equals(call.desc) || method.visibleAnnotations == null) continue;
            for (var annotation : method.visibleAnnotations) {
                if (!annotation.desc.equals("Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;") || annotation.values == null) continue;
                for (int i = 0; i + 1 < annotation.values.size(); i += 2)
                    if ("mixin".equals(annotation.values.get(i)) && OWNER.replace('/', '.').equals(annotation.values.get(i+1)))
                        return unchangedQuery(method);
            }
        }
        return false;
    }

    private static MethodNode originalQuery() {
        try (var in = OrderedSlotLoopRewrite.class.getResourceAsStream("/" + OWNER + ".class")) {
            if (in == null) return null;
            ClassNode source = new ClassNode();
            new ClassReader(in).accept(source, ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG);
            return source.methods.stream().filter(m -> m.name.equals("aco$executionTemplates") && m.desc.equals(QUERY_DESC))
                    .findFirst().orElse(null);
        } catch (IOException | IllegalArgumentException unavailable) { return null; }
    }

    private static boolean unchangedQuery(MethodNode installed) {
        if (EXPECTED_QUERY == null || !installed.tryCatchBlocks.isEmpty() || !EXPECTED_QUERY.tryCatchBlocks.isEmpty()
                || (installed.access & (ACC_STATIC | ACC_SYNCHRONIZED)) != (EXPECTED_QUERY.access & (ACC_STATIC | ACC_SYNCHRONIZED))) return false;
        List<AbstractInsnNode> expected = code(EXPECTED_QUERY), actual = code(installed);
        if (expected.size() != actual.size()) return false;
        for (int i=0; i<expected.size(); i++) {
            var a=expected.get(i); var b=actual.get(i);
            if (a.getOpcode()!=b.getOpcode() || a.getType()!=b.getType()) return false;
            if (a instanceof VarInsnNode v) { if (v.var!=((VarInsnNode)b).var) return false; }
            else if (a instanceof MethodInsnNode x) {
                var y=(MethodInsnNode)b;
                if (!x.owner.equals(y.owner) || !x.name.equals(y.name) || !x.desc.equals(y.desc) || x.itf!=y.itf) return false;
            } else if (a instanceof JumpInsnNode x) {
                if (expected.indexOf(next(x.label))!=actual.indexOf(next(((JumpInsnNode)b).label))) return false;
            } else if (!(a instanceof InsnNode)) return false;
        }
        return true;
    }

    private static List<AbstractInsnNode> code(MethodNode m) {
        var result = new ArrayList<AbstractInsnNode>();
        for (var n : m.instructions) if(n.getOpcode()>=0) result.add(n);
        return result;
    }

    private static boolean var(AbstractInsnNode node, int opcode, int local) {
        return node instanceof VarInsnNode v && v.getOpcode() == opcode && v.var == local;
    }

    private static boolean invoke(AbstractInsnNode n, String owner, String name, String desc) {
        return n instanceof MethodInsnNode m && m.getOpcode() == INVOKEINTERFACE && owner.equals(m.owner)
                && name.equals(m.name) && desc.equals(m.desc);
    }

    private static AbstractInsnNode next(AbstractInsnNode n) {
        do { n = n.getNext(); } while (n != null && n.getOpcode() < 0);
        return n;
    }

    private static AbstractInsnNode previousOpcode(AbstractInsnNode n) {
        do { n = n.getPrevious(); } while (n != null && n.getOpcode() < 0);
        return n;
    }
}
