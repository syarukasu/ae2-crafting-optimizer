package com.syaru.ae2craftingoptimizer.integration;

import static org.objectweb.asm.Opcodes.*;

import java.util.Set;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

/** Certifies the callback-free branch between the first machine probe and cached target lookup. */
public final class ProviderReceiverContinuation {
    private static final String PROVIDER = "appeng/helpers/patternprovider/PatternProviderLogic";
    private static final String TARGET = "appeng/helpers/patternprovider/PatternProviderTargetCache";
    private static final String ADV_TARGET = "net/pedroksl/advanced_ae/common/logic/AdvPatternProviderTargetCache";
    private static final String DIRECTION = "net/minecraft/core/Direction";
    private static volatile boolean providerGap;
    private static volatile boolean initialBlockGap;
    private static volatile boolean cacheGap;
    private static volatile boolean firstWrapperGap;
    private static volatile boolean directionalWrapperGap;
    private static volatile boolean wrapperLoop;
    private static volatile boolean directionalLoop;

    private ProviderReceiverContinuation() {}

    public static boolean connected() {
        return providerGap && cacheGap;
    }

    public static boolean connectsInitialEmptyBlock() {
        return initialBlockGap && connected();
    }

    public static boolean reachesFirstWrapper() {
        return firstWrapperGap && WrapperOwner.VERIFIED;
    }

    public static boolean directionalReachesFirstWrapper() {
        return directionalWrapperGap && ExecutionRouteOwners.directionalTarget();
    }

    public static boolean hasClosedWrapperLoop() {
        return wrapperLoop && WrapperOwner.LOOP_VERIFIED;
    }

    public static boolean hasClosedDirectionalLoop() {
        return directionalLoop && ExecutionRouteOwners.directionalTarget();
    }

    private static final class WrapperOwner {
        private static final String ACO = "ae2_crafting_optimizer.mixins.json:";
        private static final boolean VERIFIED = ScopedTransformOwners.matchesWovenDefinition(TARGET.replace('/', '.'),
                Set.of(ACO + "PatternProviderTargetQueryCacheMixin", ACO + "PatternProviderLazyTargetMixin"));
        private static final boolean LOOP_VERIFIED = VERIFIED || ProviderLookupWitness.matchesParallelTarget()
                && ScopedTransformOwners.matchesWovenDefinition(TARGET.replace('/', '.'), Set.of(
                        ACO + "PatternProviderTargetQueryCacheMixin", ACO + "PatternProviderLazyTargetMixin",
                        "ae2machines.mixins.json:NativeParallelProviderTargetMixin"));
    }

    public static void observe(ClassNode type) {
        if (PROVIDER.equals(type.name)) {
            var push = method(type, "pushPattern", "(Lappeng/api/crafting/IPatternDetails;[Lappeng/api/stacks/KeyCounter;)Z");
            var resolve = method(type, "findAdapter", "(L" + DIRECTION
                    + ";)Lappeng/helpers/patternprovider/PatternProviderTarget;");
            providerGap = push != null && resolve != null && machineGap(push) && cachedGap(resolve);
            initialBlockGap = providerGap && initialBlockToMachine(push);
        } else if (TARGET.equals(type.name)) {
            var resolve = method(type, "find", "()Lappeng/helpers/patternprovider/PatternProviderTarget;");
            cacheGap = resolve != null && directProbeFirst(resolve);
            boolean directToWrapper = resolve != null && directToFirstWrapper(resolve);
            firstWrapperGap = cacheGap && directToWrapper;
            // A preceding hook can run before the original direct read. The loop starts from
            // that live result, so only the corridor after that read belongs to this proof.
            wrapperLoop = directToWrapper && emptyLoopBackedge(resolve, TARGET, "aco$skipUnrequestedType");
        } else if (ADV_TARGET.equals(type.name)) {
            var resolve = method(type, "find", "(L" + DIRECTION + ";)Lappeng/helpers/patternprovider/PatternProviderTarget;");
            directionalWrapperGap = resolve != null && directToFirstWrapper(resolve, ADV_TARGET,
                    "aco$resolveDirectStorage", "aco$resolveObservedWrapper");
            directionalLoop = directionalWrapperGap && emptyLoopBackedge(resolve, ADV_TARGET, "aco$resolveObservedWrapper");
        }
    }

    private static MethodNode method(ClassNode type, String name, String desc) {
        return type.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(desc))
                .findFirst().orElse(null);
    }

    private static boolean machineGap(MethodNode method) {
        for (var ins : method.instructions) {
            if (!(ins instanceof MethodInsnNode machine) || !machine.owner.equals(PROVIDER)
                    || !isHandler(machine, "aco$useObservedMachine")
                    || !machine.desc.endsWith(")Lappeng/api/implementations/blockentities/ICraftingMachine;")) continue;
            if (!(next(machine) instanceof VarInsnNode store) || store.getOpcode() != ASTORE
                    || !load(next(store), store.var)
                    || !(next(next(store)) instanceof JumpInsnNode branch) || branch.getOpcode() != IFNULL) return false;
            for (var op = next(branch.label); op instanceof VarInsnNode var && var.getOpcode() == ALOAD; op = next(op)) {
                if (next(op) instanceof MethodInsnNode call) {
                    return PROVIDER.equals(call.owner) && isHandler(call, "aco$resolveRelevantTypes");
                }
            }
        }
        return false;
    }

    private static boolean initialBlockToMachine(MethodNode method) {
        for (var instruction : method.instructions) {
            if (!(instruction instanceof MethodInsnNode read) || !PROVIDER.equals(read.owner)
                    || !(isHandler(read, "aco$firstMachineBlock") || isHandler(read, "aco$firstMappedMachineBlock"))) continue;
            if (!(next(read) instanceof VarInsnNode block) || block.getOpcode() != ASTORE
                    || !(next(block) instanceof VarInsnNode direction) || direction.getOpcode() != ALOAD
                    || !(next(direction) instanceof MethodInsnNode opposite) || !DIRECTION.equals(opposite.owner)
                    || !(opposite.name.equals("getOpposite") || opposite.name.equals("m_122424_"))
                    || !opposite.desc.equals("()L" + DIRECTION + ";")
                    || !(next(opposite) instanceof VarInsnNode face) || face.getOpcode() != ASTORE) return false;
            var op = next(face);
            while (op instanceof VarInsnNode load && load.getOpcode() == ALOAD) {
                var after = next(load);
                if (load.var == block.var) {
                    return after instanceof MethodInsnNode machine && PROVIDER.equals(machine.owner)
                            && isHandler(machine, "aco$useObservedMachine");
                }
                op = after;
            }
            return false;
        }
        return false;
    }

    private static boolean cachedGap(MethodNode method) {
        var first = method.instructions.getFirst();
        var test = readTargetCache(first != null && first.getOpcode() < 0 ? next(first) : first);
        if (!(test instanceof JumpInsnNode branch) || branch.getOpcode() != IFNONNULL) return false;
        boolean guardedConstruction = false;
        for (var op = branch.getNext(); op != null && op != branch.label; op = op.getNext()) {
            if (!(op instanceof MethodInsnNode call)) continue;
            if (PROVIDER.equals(call.owner) && isHandler(call, "aco$forgetClosedReceiverAtConstruction")) {
                guardedConstruction = true;
            }
            if (TARGET.equals(call.owner) && call.name.equals("<init>") && !guardedConstruction) return false;
        }
        if (!guardedConstruction) return false;
        var invoke = readTargetCache(next(branch.label));
        return invoke instanceof MethodInsnNode call && TARGET.equals(call.owner) && call.name.equals("find")
                && call.desc.equals("()Lappeng/helpers/patternprovider/PatternProviderTarget;")
                && next(call) != null && next(call).getOpcode() == ARETURN;
    }

    private static AbstractInsnNode readTargetCache(AbstractInsnNode start) {
        if (!load(start, 0) || !(next(start) instanceof FieldInsnNode field)
                || field.getOpcode() != GETFIELD || !PROVIDER.equals(field.owner)
                || !field.name.equals("targetCaches") || !field.desc.equals("[L" + TARGET + ";")
                || !load(next(field), 1) || !(next(next(field)) instanceof MethodInsnNode ordinal)
                || !DIRECTION.equals(ordinal.owner) || !ordinal.desc.equals("()I")
                || !(ordinal.name.equals("ordinal") || ordinal.name.equals("m_122411_"))
                || next(ordinal) == null || next(ordinal).getOpcode() != AALOAD) return null;
        return next(next(ordinal));
    }

    private static boolean directProbeFirst(MethodNode method) {
        for (var op : method.instructions) {
            if (op instanceof JumpInsnNode || op.getOpcode() == ATHROW || op.getOpcode() == ARETURN) return false;
            if (!(op instanceof MethodInsnNode call)) continue;
            if (TARGET.equals(call.owner) && isHandler(call, "aco$observeDirectBlock")) return true;
            if (TARGET.equals(call.owner) && isHandler(call, "aco$bindQuery")) continue;
            if (call.owner.equals("org/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable")
                    && call.name.equals("<init>")) continue;
            return false;
        }
        return false;
    }

    private static boolean directToFirstWrapper(MethodNode method) {
        return directToFirstWrapper(method, TARGET, "aco$observeDirectBlock", "aco$skipUnrequestedType");
    }

    private static boolean emptyLoopBackedge(MethodNode method, String owner, String wrapper) {
        for (var op : method.instructions) {
            if (!(op instanceof MethodInsnNode call) || !owner.equals(call.owner) || !isHandler(call, wrapper)) continue;
            // No callback may run between a null wrapper result and the next iterator step.
            if (!(next(call) instanceof VarInsnNode result) || result.getOpcode() != ASTORE
                    || !load(next(result), result.var) || !(next(next(result)) instanceof JumpInsnNode empty)
                    || empty.getOpcode() != IFNULL || !(next(empty.label) instanceof JumpInsnNode repeat)
                    || repeat.getOpcode() != GOTO || !(next(repeat.label) instanceof VarInsnNode iterator)
                    || iterator.getOpcode() != ALOAD || !(next(iterator) instanceof MethodInsnNode hasNext)) return false;
            return method.instructions.indexOf(repeat.label) < method.instructions.indexOf(call)
                    && hasNext.owner.equals("java/util/Iterator") && hasNext.name.equals("hasNext")
                    && hasNext.desc.equals("()Z");
        }
        return false;
    }

    private static boolean directToFirstWrapper(MethodNode method, String owner, String find, String wrapper) {
        for (var instruction : method.instructions) {
            if (!(instruction instanceof MethodInsnNode direct) || !owner.equals(direct.owner)
                    || !isHandler(direct, find)) continue;
            var cast = next(direct);
            if (cast == null || cast.getOpcode() != CHECKCAST
                    || !(next(cast) instanceof VarInsnNode store) || store.getOpcode() != ASTORE
                    || !load(next(store), store.var)
                    || !(next(next(store)) instanceof JumpInsnNode absent) || absent.getOpcode() != IFNULL) return false;
            for (var op = next(absent.label); op != null; op = next(op)) {
                switch (op.getOpcode()) {
                    case PUTFIELD, PUTSTATIC, GETSTATIC, AASTORE, MONITORENTER, MONITOREXIT, ATHROW -> { return false; }
                    default -> { }
                }
                if (op instanceof FieldInsnNode field && (!owner.equals(field.owner)
                        || !(owner.equals(TARGET) && field.name.equals("strategies") && field.desc.equals("Ljava/util/Map;")
                            || owner.equals(ADV_TARGET) && field.name.equals("strategiesMap")
                                && field.desc.equals("Ljava/util/HashMap;")))) return false;
                if (op instanceof TypeInsnNode type && type.getOpcode() == NEW
                        && !type.desc.equals("java/util/IdentityHashMap")) return false;
                if (op instanceof InvokeDynamicInsnNode lambda
                        && (!lambda.name.equals("run") || !lambda.desc.equals("()Ljava/lang/Runnable;")
                            || !lambda.bsm.getOwner().equals("java/lang/invoke/LambdaMetafactory")
                            || !lambda.bsm.getName().equals("metafactory"))) return false;
                if (!(op instanceof MethodInsnNode call)) continue;
                if (owner.equals(call.owner) && isHandler(call, wrapper)) return true;
                if (owner.equals(ADV_TARGET) && call.owner.equals("java/util/HashMap") && call.name.equals("get")
                        && call.desc.equals("(Ljava/lang/Object;)Ljava/lang/Object;")) continue;
                if (!nativeWrapperPreparation(call)) return false;
            }
        }
        return false;
    }

    private static boolean nativeWrapperPreparation(MethodInsnNode call) {
        // The strategies argument is checked for the native IdentityHashMap at the wrapper hook.
        return switch (call.owner) {
            case "java/util/IdentityHashMap" -> call.name.equals("<init>") && call.desc.equals("(I)V");
            case "java/util/Map" -> call.name.equals("entrySet") && call.desc.equals("()Ljava/util/Set;");
            case "java/util/Set" -> call.name.equals("iterator") && call.desc.equals("()Ljava/util/Iterator;");
            case "java/util/Iterator" -> call.name.equals("hasNext") && call.desc.equals("()Z")
                    || call.name.equals("next") && call.desc.equals("()Ljava/lang/Object;");
            case "java/util/Map$Entry" -> call.name.equals("getValue") && call.desc.equals("()Ljava/lang/Object;");
            default -> false;
        };
    }

    private static boolean isHandler(MethodInsnNode method, String name) {
        return method.name.equals(name) || method.name.endsWith("$" + name);
    }

    private static boolean load(AbstractInsnNode op, int local) {
        return op instanceof VarInsnNode v && v.getOpcode() == ALOAD && v.var == local;
    }

    private static AbstractInsnNode next(AbstractInsnNode op) {
        if (op == null) return null;
        do { op = op.getNext(); } while (op != null && op.getOpcode() < 0);
        return op;
    }
}
