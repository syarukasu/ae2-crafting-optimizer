package com.syaru.ae2craftingoptimizer.integration;

import static org.objectweb.asm.Opcodes.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.IdentityHashMap;
import java.util.List;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.*;

/** Replaces the pinned success block inside executeCrafting, downstream of provider selection. */
public final class AdvancedAeOrdinaryCommitRewrite {
    private static final String CPU = "net/pedroksl/advanced_ae/common/logic/AdvCraftingCPULogic";
    private static final String JOB = "net/pedroksl/advanced_ae/common/logic/ExecutingCraftingJob";
    private static final String TRACKER = "net/pedroksl/advanced_ae/common/logic/ElapsedTimeTracker";
    private static final String CLUSTER = "net/pedroksl/advanced_ae/common/cluster/AdvCraftingCPU";
    private static final String ENERGY = "appeng/api/networking/energy/IEnergyService";
    private static final String STOCK = "appeng/crafting/inv/ListCraftingInventory";
    private static final String COUNTER = "appeng/api/stacks/KeyCounter";
    private static final String ENGINE = "com/syaru/ae2craftingoptimizer/optimization/AdvancedAeSuccessfulDelivery";
    private static final String WORK = ENGINE + "$RemainderWork";
    private static final String KEY_TYPE = "Lappeng/api/stacks/AEKeyType;";
    private static final String SIGNATURE = "1549043e762f70b78ec7840cb5fe0fcb11d28dbc54b9f8ab01ec0320bebbe99a";
    private static final String EXECUTE = "(ILappeng/me/service/CraftingService;L" + ENERGY
            + ";Lnet/minecraft/world/level/Level;)I";
    private static final Handle METAFACTORY = new Handle(H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory",
            "metafactory", "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;"
                    + "Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)"
                    + "Ljava/lang/invoke/CallSite;", false);

    private AdvancedAeOrdinaryCommitRewrite() {}

    public static boolean apply(ClassNode target) {
        if (!CPU.equals(target.name)) return false;
        var method = execute(target);
        var cut = method == null ? null : find(method);
        if (cut == null || !SIGNATURE.equals(fingerprint(cut)) || !isolated(method, cut)) return false;
        try {
            if (!expandFrames(target, method)) return false;
        } catch (IllegalArgumentException | IllegalStateException unsupportedFrames) {
            return false;
        }

        var code = new InsnList();
        code.add(new VarInsnNode(ALOAD, 3));
        code.add(new VarInsnNode(DLOAD, 15));
        code.add(new VarInsnNode(ALOAD, 10));
        code.add(new VarInsnNode(ALOAD, 11));
        code.add(new VarInsnNode(ALOAD, 5));
        code.add(new FieldInsnNode(GETFIELD, JOB, "waitingFor", "L" + STOCK + ";"));
        code.add(new VarInsnNode(ALOAD, 5));
        code.add(new FieldInsnNode(GETFIELD, JOB, "timeTracker", "L" + TRACKER + ";"));
        var workType = Type.getMethodType("(L" + TRACKER + ";J" + KEY_TYPE + ")V");
        code.add(new InvokeDynamicInsnNode("add", "()L" + WORK + ";", METAFACTORY, workType,
                new Handle(H_INVOKEVIRTUAL, TRACKER, "addMaxItems", "(J" + KEY_TYPE + ")V", false), workType));
        code.add(new MethodInsnNode(INVOKESTATIC, ENGINE, "settle", "(L" + ENERGY + ";DL" + COUNTER
                + ";L" + COUNTER + ";L" + STOCK + ";L" + TRACKER + ";L" + WORK + ";)V", false));
        code.add(new IincInsnNode(6, 1));
        method.instructions.insertBefore(cut.first, code);
        for (var ins = cut.first; ins != cut.end;) {
            var next = ins.getNext();
            if (ins.getOpcode() >= 0 || ins instanceof FrameNode) method.instructions.remove(ins);
            ins = next;
        }
        method.maxStack = Math.max(method.maxStack, 8);
        return true;
    }

    private static MethodNode execute(ClassNode node) {
        return node.methods.stream().filter(m -> m.name.equals("executeCrafting") && m.desc.equals(EXECUTE))
                .findFirst().orElse(null);
    }

    private record Cut(AbstractInsnNode first, AbstractInsnNode end) {}

    private static Cut find(MethodNode method) {
        AbstractInsnNode start = null;
        AbstractInsnNode end = null;
        for (var ins : method.instructions) {
            if (ins instanceof FieldInsnNode f && f.getOpcode() == GETSTATIC
                    && f.owner.equals("appeng/api/config/Actionable") && f.name.equals("MODULATE")) {
                var power = previousOpcode(f);
                if (power instanceof VarInsnNode v && v.getOpcode() == DLOAD && v.var == 15) {
                    if (start != null) return null;
                    start = previousOpcode(power);
                }
            }
            if (ins instanceof MethodInsnNode m && m.owner.equals(CLUSTER) && m.name.equals("markDirty")
                    && m.desc.equals("()V")) {
                if (end != null) return null;
                end = previousOpcode(previousOpcode(m));
            }
        }
        return start != null && end != null && method.instructions.indexOf(start) < method.instructions.indexOf(end)
                ? new Cut(start, end) : null;
    }

    private static AbstractInsnNode previousOpcode(AbstractInsnNode instruction) {
        var previous = instruction == null ? null : instruction.getPrevious();
        while (previous != null && previous.getOpcode() < 0) previous = previous.getPrevious();
        return previous;
    }

    private static boolean isolated(MethodNode method, Cut cut) {
        var inside = new IdentityHashMap<AbstractInsnNode, Boolean>();
        for (var ins = cut.first; ins != cut.end; ins = ins.getNext()) inside.put(ins, Boolean.TRUE);
        for (var handler : method.tryCatchBlocks) {
            if (inside.containsKey(handler.start) || inside.containsKey(handler.end)
                    || inside.containsKey(handler.handler)) return false;
        }
        for (var ins : method.instructions) {
            if (inside.containsKey(ins)) continue;
            if (ins instanceof JumpInsnNode jump && inside.containsKey(jump.label)) return false;
            if (ins instanceof TableSwitchInsnNode table && (inside.containsKey(table.dflt)
                    || table.labels.stream().anyMatch(inside::containsKey))) return false;
            if (ins instanceof LookupSwitchInsnNode lookup && (inside.containsKey(lookup.dflt)
                    || lookup.labels.stream().anyMatch(inside::containsKey))) return false;
        }
        return true;
    }

    private static boolean expandFrames(ClassNode target, MethodNode method) {
        var copy = new ClassNode();
        var writer = new ClassWriter(0);
        target.accept(writer);
        new ClassReader(writer.toByteArray()).accept(copy, ClassReader.EXPAND_FRAMES);
        var expanded = execute(copy);
        if (expanded == null) return false;
        var from = frames(expanded);
        var to = frames(method);
        if (from.size() != to.size()) return false;
        for (var frame : from) {
            if (frame.local.stream().anyMatch(LabelNode.class::isInstance)
                    || frame.stack.stream().anyMatch(LabelNode.class::isInstance)) return false;
        }
        for (int i = 0; i < to.size(); i++) {
            var frame = from.get(i);
            method.instructions.set(to.get(i), new FrameNode(F_FULL, frame.local.size(), frame.local.toArray(),
                    frame.stack.size(), frame.stack.toArray()));
        }
        return true;
    }

    private static List<FrameNode> frames(MethodNode method) {
        var result = new ArrayList<FrameNode>();
        for (var ins : method.instructions) if (ins instanceof FrameNode frame) result.add(frame);
        return result;
    }

    static String fingerprint(ClassNode node) {
        var method = execute(node);
        var cut = method == null ? null : find(method);
        return cut == null ? "" : fingerprint(cut);
    }

    private static String fingerprint(Cut cut) {
        var positions = new IdentityHashMap<LabelNode, Integer>();
        int position = 0;
        for (var ins = cut.first; ins != cut.end; ins = ins.getNext()) {
            if (ins instanceof LabelNode label) positions.put(label, position);
            if (ins.getOpcode() >= 0) position++;
        }
        var fingerprint = new StringBuilder();
        for (var ins = cut.first; ins != cut.end; ins = ins.getNext()) {
            if (ins.getOpcode() < 0) continue;
            fingerprint.append(ins.getOpcode()).append(':');
            if (ins instanceof VarInsnNode v) fingerprint.append(v.var);
            else if (ins instanceof IincInsnNode inc) fingerprint.append(inc.var).append(',').append(inc.incr);
            else if (ins instanceof TypeInsnNode type) fingerprint.append(type.desc);
            else if (ins instanceof FieldInsnNode f) fingerprint.append(f.owner).append('.').append(f.name).append(f.desc);
            else if (ins instanceof MethodInsnNode m) fingerprint.append(m.owner).append('.').append(m.name).append(m.desc).append(m.itf);
            else if (ins instanceof JumpInsnNode jump) {
                if (!positions.containsKey(jump.label)) return "";
                fingerprint.append(positions.get(jump.label));
            } else if (!(ins instanceof InsnNode)) return "";
            fingerprint.append('\n');
        }
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(
                    fingerprint.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException missing) {
            throw new AssertionError(missing);
        }
    }
}
