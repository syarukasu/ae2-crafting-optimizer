package com.syaru.ae2craftingoptimizer.integration;

import static org.objectweb.asm.Opcodes.*;
import java.util.List;
import org.objectweb.asm.tree.*;

/** Replaces only the installed GTm handler collection, leaving capability dispatch and writes native. */
public final class GtCapabilityTraitsRewrite {
    private static final String TARGET = "com/gregtechceu/gtceu/api/machine/MetaMachine";
    private static final String TRAIT = "com/gregtechceu/gtceu/api/machine/trait/MachineTrait";
    private static final String COLLECTOR = "com/syaru/ae2craftingoptimizer/optimization/GtCapabilityTraits";
    private static final String FACE = "Lnet/minecraft/core/Direction;";
    private static final String ITEM = "getItemHandlerCap(" + FACE + "Z)Lnet/minecraftforge/items/IItemHandlerModifiable;";
    private static final String FLUID = "getFluidHandlerCap(" + FACE + "Z)Lcom/gregtechceu/gtceu/api/transfer/fluid/IFluidHandlerModifiable;";
    private static final String ITEM_CODE = "a8c2393b93d289e6ac3340102139503f2f3b8c42d66ad26b757f5b059822202b";
    private static final String FLUID_CODE = "f0bd20f02b954826f0aa544b312028914f04ba2eb76a5bd437d3b3207f8bcb41";

    private GtCapabilityTraitsRewrite() {}

    public static boolean apply(ClassNode target) {
        if (!TARGET.equals(target.name)
                || !ITEM_CODE.equals(ProviderRouteOwnership.digest(target, List.of(ITEM)))
                || !FLUID_CODE.equals(ProviderRouteOwnership.digest(target, List.of(FLUID)))
                || !nativeFaceCheck(target, "lambda$getItemHandlerCap$6")
                || !nativeFaceCheck(target, "lambda$getFluidHandlerCap$7")) return false;
        var items = source(target, ITEM);
        var fluids = source(target, FLUID);
        if (items == null || fluids == null) return false;
        items.replace("items");
        fluids.replace("fluids");
        return true;
    }

    private static boolean nativeFaceCheck(ClassNode target, String name) {
        var method = method(target, name + "(" + FACE + "L" + TRAIT + ";)Z");
        if (method == null || (method.access & (ACC_STATIC | ACC_SYNCHRONIZED)) != ACC_STATIC
                || !method.tryCatchBlocks.isEmpty()) return false;
        var body = java.util.Arrays.stream(method.instructions.toArray())
                .filter(insn -> insn.getOpcode() >= 0).toList();
        return body.size() == 4 && body.get(0) instanceof VarInsnNode owner
                && owner.getOpcode() == ALOAD && owner.var == 1
                && body.get(1) instanceof VarInsnNode side && side.getOpcode() == ALOAD && side.var == 0
                && body.get(2) instanceof MethodInsnNode call && call.getOpcode() == INVOKEVIRTUAL
                && TRAIT.equals(call.owner) && "hasCapability".equals(call.name) && ("(" + FACE + ")Z").equals(call.desc)
                && body.get(3).getOpcode() == IRETURN;
    }

    private static MethodNode method(ClassNode target, String sig) {
        return target.methods.stream().filter(m -> (m.name + m.desc).equals(sig)).findFirst().orElse(null);
    }

    private static Site source(ClassNode target, String sig) {
        var method = method(target, sig);
        if (method == null) return null;
        MethodInsnNode start = null;
        for (var insn : method.instructions) {
            if (!(insn instanceof MethodInsnNode call)) continue;
            if ("java/util/List".equals(call.owner) && "stream".equals(call.name)) start = call;
            if (start != null && "java/util/stream/Stream".equals(call.owner) && "toList".equals(call.name)) {
                for (var within = start.getNext(); within != call; within = within.getNext()) {
                    if (within instanceof FrameNode) return null;
                }
                return new Site(method, start, call);
            }
        }
        return null;
    }

    private record Site(MethodNode method, MethodInsnNode start, MethodInsnNode end) {
        void replace(String helper) {
            var instructions = method.instructions;
            instructions.insertBefore(start, new VarInsnNode(ALOAD, 1));
            instructions.insertBefore(start,
                    new MethodInsnNode(INVOKESTATIC, COLLECTOR, helper, "(Ljava/util/List;" + FACE + ")Ljava/util/List;", false));
            var limit = end.getNext();
            for (AbstractInsnNode next = start; next != limit;) {
                var after = next.getNext();
                if (next.getOpcode() >= 0) instructions.remove(next);
                next = after;
            }
        }
    }
}
