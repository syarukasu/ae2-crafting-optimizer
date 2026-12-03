package com.syaru.ae2craftingoptimizer.integration;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.KeyCounter;
import java.lang.invoke.CallSite;
import java.lang.invoke.ConstantCallSite;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashSet;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

/** Adapts the receiver only at the pinned Thunderbolt selection site. Its native identity stays in the iterator. */
public final class GtThunderboltBridge {
    private static final String ADVANCED_CPU = "net.pedroksl.advanced_ae.common.logic.AdvCraftingCPULogic";
    private static final String EXECUTOR = "com.moakiee.thunderbolt.core.crafting.batch.BatchExecutor";
    private static final String RUN = "runBatchOnly";
    private static final String ADVANCED_RUN = "aco$runAdvancedBatch";
    private static final String ADVANCED_MIXIN = "com.moakiee.thunderbolt.mixin.compat.advancedae.AdvCraftingCpuLogicBatchMixin";
    private static final String ADVANCED_ENTRY = "(ILcom/moakiee/thunderbolt/core/crafting/batch/BatchCpuAccounting$Mode;"
            + "Lappeng/me/service/CraftingService;Lappeng/api/networking/energy/IEnergyService;"
            + "Lcom/moakiee/thunderbolt/api/crafting/batch/BatchJobView;Lappeng/crafting/inv/ListCraftingInventory;"
            + "Ljava/util/Map;Ljava/lang/Runnable;)Lcom/moakiee/thunderbolt/core/crafting/batch/BatchExecutor$BatchRunResult;";
    private static final String API = "com/moakiee/thunderbolt/api/crafting/batch/IBatchCraftingProvider";
    private static final String BRIDGE = "com/syaru/ae2craftingoptimizer/integration/GtThunderboltBridge";
    private static final StackWalker WAVES = StackWalker.getInstance();

    public interface Buffer {
        long aco$batchCapacity(IPatternDetails pattern);
        long aco$pushBatch(IPatternDetails pattern, KeyCounter[] single, long offered);
        Object aco$batchView();
    }

    private GtThunderboltBridge() {}

    public static boolean install(ClassNode target) {
        if (!EXECUTOR.replace('.', '/').equals(target.name)) return false;
        InsnList body = null;
        AbstractInsnNode[] matched = null;
        for (var method : target.methods) {
            if (!method.name.equals("runBatchOnly")) continue;
            for (var insn : method.instructions) {
                if (!(insn instanceof TypeInsnNode test) || test.getOpcode() != Opcodes.INSTANCEOF || !API.equals(test.desc)) continue;
                if (body != null
                        || !(code(test, false) instanceof VarInsnNode local) || local.getOpcode() != Opcodes.ALOAD
                        || !(code(test, true) instanceof JumpInsnNode branch) || branch.getOpcode() != Opcodes.IFEQ
                        || !(code(branch, true) instanceof VarInsnNode load) || load.getOpcode() != Opcodes.ALOAD || load.var != local.var
                        || !(code(load, true) instanceof TypeInsnNode cast) || cast.getOpcode() != Opcodes.CHECKCAST || !API.equals(cast.desc)
                        || !(code(cast, true) instanceof VarInsnNode store) || store.getOpcode() != Opcodes.ASTORE) return false;
                body = method.instructions;
                matched = new AbstractInsnNode[]{local,test,branch,load,cast,store};
            }
        }
        if (body == null) return false;
        var provider = (VarInsnNode) matched[0];
        var reject = (JumpInsnNode) matched[2];
        var batch = (VarInsnNode) matched[5];
        var replacement = new InsnList();
        replacement.add(new VarInsnNode(Opcodes.ALOAD, provider.var));
        replacement.add(new MethodInsnNode(Opcodes.INVOKESTATIC, BRIDGE, "candidate",
                "(Ljava/lang/Object;)Ljava/lang/Object;", false));
        replacement.add(new TypeInsnNode(Opcodes.CHECKCAST, API));
        replacement.add(new VarInsnNode(Opcodes.ASTORE, batch.var));
        replacement.add(new VarInsnNode(Opcodes.ALOAD, batch.var));
        replacement.add(new JumpInsnNode(Opcodes.IFNULL, reject.label));
        body.insertBefore(provider, replacement);
        for (var node : matched) body.remove(node);
        try {
            installAdvancedEntry(target);
        } catch (RuntimeException | LinkageError unavailable) {
            // The original provider selection rewrite is already installed and can still identify the caller.
        }
        return true;
    }

    /** Specializes the existing forwarding chain without passing an ambient flag to callback reentry. */
    private static void installAdvancedEntry(ClassNode target) {
        if (target.methods.stream().anyMatch(method -> ADVANCED_RUN.equals(method.name))) return;
        var writer = new ClassWriter(0);
        target.accept(writer);
        var snapshot = new ClassNode();
        new ClassReader(writer.toByteArray()).accept(snapshot, 0);
        var copies = new ArrayList<MethodNode>();
        var descriptors = new HashSet<String>();
        String descriptor = ADVANCED_ENTRY;
        while (descriptors.add(descriptor)) {
            MethodNode method = method(snapshot, RUN, descriptor);
            if (method == null || (method.access & (Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC))
                    != (Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC)) return;
            MethodInsnNode forward = null;
            MethodInsnNode select = null;
            for (var instruction : method.instructions) {
                if (!(instruction instanceof MethodInsnNode call) || call.getOpcode() != Opcodes.INVOKESTATIC) continue;
                if (target.name.equals(call.owner) && RUN.equals(call.name)) {
                    if (forward != null || code(call, true) == null || code(call, true).getOpcode() != Opcodes.ARETURN) return;
                    forward = call;
                } else if (BRIDGE.equals(call.owner) && "candidate".equals(call.name)) {
                    if (select != null || !"(Ljava/lang/Object;)Ljava/lang/Object;".equals(call.desc)) return;
                    select = call;
                }
            }
            if ((forward == null) == (select == null)) return;
            method.name = ADVANCED_RUN;
            method.access |= Opcodes.ACC_SYNTHETIC;
            copies.add(method);
            if (select != null) {
                select.name = "advancedCandidate";
                target.methods.addAll(copies);
                return;
            }
            forward.name = ADVANCED_RUN;
            descriptor = forward.desc;
        }
    }

    private static MethodNode method(ClassNode target, String name, String descriptor) {
        for (var method : target.methods) {
            if (name.equals(method.name) && descriptor.equals(method.desc)) return method;
        }
        return null;
    }

    public static boolean bindAdvancedCall(ClassNode target) {
        if (!ADVANCED_CPU.replace('.', '/').equals(target.name)) return false;
        MethodNode owner = null;
        MethodInsnNode selected = null;
        for (var method : target.methods) {
            if (!method.name.endsWith("thunderbolt$wrapExecuteCrafting")
                    || !isThunderboltWrapper(method)) continue;
            for (var instruction : method.instructions) {
                if (!(instruction instanceof MethodInsnNode call) || call.getOpcode() != Opcodes.INVOKESTATIC
                        || !EXECUTOR.replace('.', '/').equals(call.owner) || !RUN.equals(call.name)) continue;
                if (selected != null || !ADVANCED_ENTRY.equals(call.desc)) return false;
                owner = method;
                selected = call;
            }
        }
        if (selected == null) return false;
        var bootstrap = new Handle(Opcodes.H_INVOKESTATIC, BRIDGE, "linkAdvancedBatch",
                "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;"
                + "Ljava/lang/Class;)Ljava/lang/invoke/CallSite;", false);
        owner.instructions.set(selected, new InvokeDynamicInsnNode(RUN, selected.desc,
                bootstrap, Type.getObjectType(selected.owner)));
        return true;
    }

    private static boolean isThunderboltWrapper(MethodNode method) {
        if (method.visibleAnnotations == null) return false;
        for (var annotation : method.visibleAnnotations) {
            if (!"Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;".equals(annotation.desc)) continue;
            for (int index = 0; annotation.values != null && index + 1 < annotation.values.size(); index += 2) {
                if ("mixin".equals(annotation.values.get(index))
                        && ADVANCED_MIXIN.equals(annotation.values.get(index + 1))) return true;
            }
        }
        return false;
    }

    public static CallSite linkAdvancedBatch(MethodHandles.Lookup caller, String name, MethodType type, Class<?> executor)
            throws NoSuchMethodException, IllegalAccessException {
        if (RUN.equals(name) && ADVANCED_CPU.equals(caller.lookupClass().getName()) && EXECUTOR.equals(executor.getName())) {
            try {
                var specialized = caller.findStatic(executor, ADVANCED_RUN, type);
                return new ConstantCallSite(specialized);
            } catch (NoSuchMethodException | IllegalAccessException unavailable) {
                // Link the original method directly so its immediate caller remains AdvancedAE.
            }
        }
        return new ConstantCallSite(caller.findStatic(executor, name, type));
    }

    private static AbstractInsnNode code(AbstractInsnNode node, boolean forward) {
        do {
            node = forward ? node.getNext() : node.getPrevious();
        } while (node != null && node.getOpcode() < 0
                && node.getType() != AbstractInsnNode.FRAME);
        return node;
    }

    public static Object candidate(Object provider) {
        if (Api.TYPE == null) return null;
        if (Api.TYPE.isInstance(provider)) return provider;
        if (!(provider instanceof Buffer buffer) || !inAdvancedWave()) return null;
        return viewCandidate(buffer);
    }

    public static Object advancedCandidate(Object provider) {
        if (Api.TYPE == null) return null;
        if (Api.TYPE.isInstance(provider)) return provider;
        return provider instanceof Buffer buffer ? viewCandidate(buffer) : null;
    }

    private static Object viewCandidate(Buffer buffer) {
        try {
            return buffer.aco$batchView();
        } catch (RuntimeException | LinkageError unavailable) {
            return null;
        }
    }

    public static Object view(Buffer receiver) {
        if (Api.TYPE == null) return null;
        return Proxy.newProxyInstance(Api.TYPE.getClassLoader(), new Class<?>[]{Api.TYPE},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getBatchCapacity" -> receiver.aco$batchCapacity((IPatternDetails) args[0]);
                    case "pushBatch" -> receiver.aco$pushBatch((IPatternDetails) args[0],
                            (KeyCounter[]) args[1], (long) args[2]);
                    case "toString" -> "ACO GT buffer batch";
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> InvocationHandler.invokeDefault(proxy, method, args);
                });
    }

    private static final class Api {
        private static final Class<?> TYPE = load();
        private static Class<?> load() {
            try {
                return Class.forName(API.replace('/', '.'), false, GtThunderboltBridge.class.getClassLoader());
            } catch (ClassNotFoundException | SecurityException | LinkageError unavailable) {
                return null;
            }
        }
    }

    private static boolean inAdvancedWave() {
        return WAVES.walk(frames -> {
            var iterator = frames.iterator();
            boolean executor = false;
            while (iterator.hasNext()) {
                var frame = iterator.next();
                if (EXECUTOR.equals(frame.getClassName()) && "runBatchOnly".equals(frame.getMethodName())) {
                    executor = true;
                } else if (executor) {
                    return ADVANCED_CPU.equals(frame.getClassName())
                            && frame.getMethodName().contains("thunderbolt$wrapExecuteCrafting");
                }
            }
            return false;
        });
    }

    public static long accepted(long present, long units, long offered) {
        // Only existing positive rows are eligible, so updating the row cannot resize the table.
        if (present <= 0 || units <= 0 || offered <= 0) return 0;
        return Math.min(offered, (Long.MAX_VALUE - present) / units);
    }
}
