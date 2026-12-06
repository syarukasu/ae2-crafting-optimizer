package com.syaru.ae2craftingoptimizer.integration;

import java.util.ArrayList;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

/** Replaces the installed holder's private cache while leaving the surrounding calls in place. */
public final class MekanismFaceSlotsRewrite implements Opcodes {
    private static final String HOLDER = "mekanism/common/capabilities/holder/ConfigHolder";
    private static final String INFO = "mekanism/common/tile/component/config/slot/ISlotInfo";
    private static final String FACE = "Lnet/minecraft/core/Direction;";
    private static final String TABLE = "com/syaru/ae2craftingoptimizer/mekanism/MekanismFaceSlots";
    private static final String TABLE_DESC = "L" + TABLE + ";";
    private static final String MAP = "java/util/Map";
    private static final String MAP_DESC = "L" + MAP + ";";
    private static final String FIELD = "cachedSlotInfo";
    private static final String FACE_READER = "aco$readCachedFactoryInfo";
    private static final String OBJECT = "Ljava/lang/Object;";
    private static final String MERGED = "Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;";
    private static final String OWN_FACE = "com/syaru/ae2craftingoptimizer/mekanism/MekanismNativeSlotAccess$Face";

    private MekanismFaceSlotsRewrite() {}

    public static boolean apply(ClassNode owner) {
        return apply(owner, null);
    }

    public static boolean apply(ClassNode owner, String nativeSlotFaceMixin) {
        // Mixin has merged fields, handlers, accessors, interfaces and overwrites before postApply.
        // A private field can only be retyped when the installed class still owns this surface.
        boolean ownFace = owner.interfaces.contains(OWN_FACE);
        if (!owner.name.equals(HOLDER) || owner.fields.size() != 7 || owner.methods.size() != (ownFace ? 11 : 8)
                || owner.interfaces.size() != (ownFace ? 2 : 1)
                || !owner.interfaces.contains("mekanism/common/capabilities/holder/IHolder")) return false;
        for (var method : owner.methods) {
            if (method.visibleAnnotations == null) continue;
            for (var annotation : method.visibleAnnotations) {
                if (!annotation.desc.equals(MERGED)) continue;
                if (!ownFace || (!method.name.equals("aco$selectInputSlot") && !method.name.equals("aco$tryFactoryInputSlot")
                        && !method.name.equals(FACE_READER)) || annotation.values == null
                        || nativeSlotFaceMixin == null || !annotation.values.contains(nativeSlotFaceMixin)) return false;
            }
        }
        var field = owner.fields.stream().filter(f -> f.name.equals(FIELD) && f.desc.equals(MAP_DESC)
                && (f.access & (ACC_PRIVATE | ACC_FINAL | ACC_STATIC)) == (ACC_PRIVATE | ACC_FINAL)).findFirst().orElse(null);
        var constructor = find(owner, "<init>", "(Ljava/util/function/Supplier;Ljava/util/function/Supplier;)V");
        var getter = find(owner, "getSlotInfo", "(" + FACE + ")L" + INFO + ";");
        if (field == null || constructor == null || getter == null) return false;
        MethodNode faceReader = ownFace ? find(owner, FACE_READER, "(" + FACE + FACE + ")" + OBJECT) : null;
        FieldInsnNode missStub = faceReader == null ? null : faceReaderStub(faceReader);
        if (ownFace && (missStub == null || owner.fields.stream().noneMatch(f -> f.name.equals("lastDirection")
                && f.desc.equals(FACE) && (f.access & (ACC_PRIVATE | ACC_STATIC)) == ACC_PRIVATE))) return false;

        var refs = new ArrayList<FieldInsnNode>(6);
        for (var method : owner.methods) {
            for (var insn : method.instructions) {
                if (!(insn instanceof FieldInsnNode ref) || !ref.owner.equals(HOLDER) || !ref.name.equals(FIELD)) continue;
                if ((method != constructor && method != getter) || !ref.desc.equals(MAP_DESC)) return false;
                refs.add(ref);
            }
        }
        if (refs.size() != 6 || !opcode(refs.get(0), PUTFIELD)
                || refs.subList(1, refs.size()).stream().anyMatch(ref -> !opcode(ref, GETFIELD))) return false;
        var create = opcodesBefore(refs.get(0), 4);
        if (!(create[0] instanceof TypeInsnNode allocate) || allocate.getOpcode() != NEW
                || !allocate.desc.equals("java/util/EnumMap") || !opcode(create[1], DUP)
                || !(create[2] instanceof LdcInsnNode keyType)
                || !Type.getType(FACE).equals(keyType.cst)
                || !call(create[3], INVOKESPECIAL, "java/util/EnumMap", "<init>", "(Ljava/lang/Class;)V")
                || !straightLine(create[0], refs.get(0))) return false;

        var clear = next(refs.get(1));
        var hit = previous(refs.get(2));
        var hitCode = opcodesFrom(hit, 10);
        var put = next(next(next(refs.get(5))));
        if (!call(clear, INVOKEINTERFACE, MAP, "clear", "()V")
                || !load(hitCode[0], 0) || hitCode[1] != refs.get(2) || !load(hitCode[2], 1)
                || !call(hitCode[3], INVOKEINTERFACE, MAP, "containsKey", "(" + OBJECT + ")Z")
                || !(hitCode[4] instanceof JumpInsnNode miss) || miss.getOpcode() != IFEQ
                || !load(hitCode[5], 0) || hitCode[6] != refs.get(3) || !load(hitCode[7], 1)
                || !call(hitCode[8], INVOKEINTERFACE, MAP, "get", "(" + OBJECT + ")" + OBJECT)
                || !(hitCode[9] instanceof TypeInsnNode cast) || cast.getOpcode() != CHECKCAST
                || !cast.desc.equals(INFO) || !opcode(next(cast), ARETURN)
                || !straightLine(hit, next(cast))
                || !load(next(refs.get(5)), 1) || !load(next(next(refs.get(5))), 3)
                || !call(put, INVOKEINTERFACE, MAP, "put", "(" + OBJECT + OBJECT + ")" + OBJECT)
                || !opcode(put.getNext(), POP)) return false;

        var callbackTarget = refs.get(4);
        var nullCheck = next(next(callbackTarget));
        var listener = next(next(nullCheck));
        if (!(listener instanceof InvokeDynamicInsnNode bind) || !bind.name.equals("accept")
                || !opcode(next(callbackTarget), DUP) || !opcode(next(nullCheck), POP)
                || !call(nullCheck, INVOKESTATIC, "java/util/Objects", "requireNonNull", "(" + OBJECT + ")" + OBJECT)
                || !bind.desc.equals("(" + MAP_DESC + ")Ljava/util/function/Consumer;")
                || bind.bsmArgs.length != 3 || !(bind.bsmArgs[1] instanceof Handle remove)
                || remove.getTag() != H_INVOKEINTERFACE || !remove.getOwner().equals(MAP)
                || !remove.getName().equals("remove") || !remove.getDesc().equals("(" + OBJECT + ")" + OBJECT)) {
            return false;
        }

        field.desc = TABLE_DESC;
        field.signature = null;
        for (var ref : refs) ref.desc = TABLE_DESC;
        allocate.desc = TABLE;
        constructor.instructions.remove(create[2]);
        constructor.instructions.set(create[3], tableCall(INVOKESPECIAL, "<init>", "()V"));
        getter.instructions.set(clear, tableCall(INVOKEVIRTUAL, "clear", "()V"));
        bind.desc = "(" + TABLE_DESC + ")Ljava/util/function/Consumer;";
        bind.bsmArgs[1] = new Handle(H_INVOKEVIRTUAL, TABLE, "remove", remove.getDesc(), false);
        getter.instructions.remove(put.getNext());
        getter.instructions.set(put, tableCall(INVOKEVIRTUAL, "write", "(" + FACE + OBJECT + ")V"));

        // Keep the original miss label and frames. Slot 3 is the existing slot-info local,
        // which is assigned on all original miss paths before being read.
        var read = new InsnList();
        read.add(hitCode[0].clone(null));
        read.add(refs.get(2).clone(null));
        read.add(new VarInsnNode(ALOAD, 1));
        read.add(tableCall(INVOKEVIRTUAL, "read", "(" + FACE + ")" + OBJECT));
        read.add(new InsnNode(DUP));
        read.add(new VarInsnNode(ASTORE, 3));
        read.add(new FieldInsnNode(GETSTATIC, TABLE, "MISS", OBJECT));
        read.add(new JumpInsnNode(IF_ACMPEQ, miss.label));
        read.add(new VarInsnNode(ALOAD, 3));
        getter.instructions.insertBefore(hit, read);
        for (int i = 0; i < 9; i++) getter.instructions.remove(hitCode[i]);
        if (faceReader != null) installFaceReader(faceReader, missStub);
        return true;
    }

    private static FieldInsnNode faceReaderStub(MethodNode method) {
        var first = method.instructions.getFirst();
        while (first != null && first.getOpcode() < 0) first = first.getNext();
        return (method.access & (ACC_PRIVATE | ACC_STATIC | ACC_SYNCHRONIZED)) == ACC_PRIVATE
                && method.tryCatchBlocks.isEmpty()
                && first instanceof FieldInsnNode ref && ref.getOpcode() == GETSTATIC
                && ref.owner.equals(TABLE) && ref.name.equals("MISS") && ref.desc.equals(OBJECT)
                && opcode(next(ref), ARETURN) && next(next(ref)) == null ? ref : null;
    }

    private static void installFaceReader(MethodNode method, FieldInsnNode missStub) {
        var code = new InsnList();
        code.add(new VarInsnNode(ALOAD, 0));
        code.add(new FieldInsnNode(GETFIELD, HOLDER, FIELD, TABLE_DESC));
        code.add(new VarInsnNode(ALOAD, 1));
        code.add(new VarInsnNode(ALOAD, 2));
        code.add(new VarInsnNode(ALOAD, 0));
        code.add(new FieldInsnNode(GETFIELD, HOLDER, "lastDirection", FACE));
        code.add(tableCall(INVOKEVIRTUAL, "readWhenFacing", "(" + FACE + FACE + FACE + ")" + OBJECT));
        method.instructions.insertBefore(missStub, code);
        method.instructions.remove(missStub);
        method.maxStack = Math.max(method.maxStack, 4);
    }

    private static MethodNode find(ClassNode node, String name, String desc) {
        return node.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(desc)).findFirst().orElse(null);
    }

    private static MethodInsnNode tableCall(int opcode, String name, String desc) {
        return new MethodInsnNode(opcode, TABLE, name, desc, false);
    }

    private static boolean call(AbstractInsnNode node, int opcode, String owner, String name, String desc) {
        return node instanceof MethodInsnNode method && node.getOpcode() == opcode && method.owner.equals(owner)
                && method.name.equals(name) && method.desc.equals(desc);
    }

    private static boolean load(AbstractInsnNode node, int local) {
        return node instanceof VarInsnNode var && var.getOpcode() == ALOAD && var.var == local;
    }

    private static boolean opcode(AbstractInsnNode node, int opcode) {
        return node != null && node.getOpcode() == opcode;
    }

    private static boolean straightLine(AbstractInsnNode start, AbstractInsnNode end) {
        for (var node = start.getNext(); node != end; node = node.getNext()) {
            if (node instanceof FrameNode) return false;
        }
        return true;
    }

    private static AbstractInsnNode[] opcodesBefore(AbstractInsnNode from, int count) {
        var result = new AbstractInsnNode[count];
        for (int i = count - 1; i >= 0; i--) result[i] = from = previous(from);
        return result;
    }

    private static AbstractInsnNode[] opcodesFrom(AbstractInsnNode from, int count) {
        var result = new AbstractInsnNode[count];
        for (int i = 0; i < count; i++) {
            result[i] = from;
            from = next(from);
        }
        return result;
    }

    private static AbstractInsnNode previous(AbstractInsnNode node) {
        do {
            node = node == null ? null : node.getPrevious();
        } while (node != null && node.getOpcode() < 0);
        return node;
    }

    private static AbstractInsnNode next(AbstractInsnNode node) {
        do {
            node = node == null ? null : node.getNext();
        } while (node != null && node.getOpcode() < 0);
        return node;
    }
}
