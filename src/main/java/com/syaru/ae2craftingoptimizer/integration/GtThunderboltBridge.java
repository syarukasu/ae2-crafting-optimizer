package com.syaru.ae2craftingoptimizer.integration;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.KeyCounter;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

/** Adapts the receiver only at the pinned Thunderbolt selection site. Its native identity stays in the iterator. */
public final class GtThunderboltBridge {
    private static final String ADVANCED_CPU = "net.pedroksl.advanced_ae.common.logic.AdvCraftingCPULogic";
    private static final String EXECUTOR = "com.moakiee.thunderbolt.core.crafting.batch.BatchExecutor";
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
        return true;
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
