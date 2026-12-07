package com.syaru.ae2craftingoptimizer.integration;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.inv.ListCraftingInventory;
import appeng.crafting.pattern.AECraftingPattern;
import appeng.crafting.pattern.AEProcessingPattern;
import appeng.me.service.CraftingService;
import com.google.common.collect.Iterators;
import com.syaru.ae2craftingoptimizer.access.BulkProviderMembershipAccess;
import com.syaru.ae2craftingoptimizer.access.ExactCraftingInventoryAccess;
import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import com.syaru.ae2craftingoptimizer.integration.storage.InfinityRefreshTrace;
import com.syaru.ae2craftingoptimizer.optimization.CraftingInputReadiness;
import com.syaru.ae2craftingoptimizer.optimization.ProcessingExecutionProgram;
import java.lang.invoke.CallSite;
import java.lang.invoke.ConstantCallSite;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.Set;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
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
    private static final String HELPER = "com/moakiee/thunderbolt/core/crafting/batch/ParallelBatchCpuHelper";
    private static final String SHARED_INPUTS = "com/moakiee/thunderbolt/core/crafting/batch/SharedBatchInputs";
    private static final String PATTERN_LOOKUP = "com.moakiee.thunderbolt.core.crafting.pattern.IProviderLookupPattern";
    private static final String CRAFTING_SERVICE = "appeng/me/service/CraftingService";
    private static final String SHARED_INPUT_DESC = "(Lappeng/api/crafting/IPatternDetails;)Z";
    private static final String BULK = "(Lappeng/api/crafting/IPatternDetails;Lappeng/crafting/inv/ListCraftingInventory;JZ"
            + "Ljava/util/Map;Lnet/minecraft/world/level/Level;)L" + HELPER + "$BulkResult;";
    private static final String LINK = "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;"
            + "Ljava/lang/invoke/MethodType;Ljava/lang/Class;)Ljava/lang/invoke/CallSite;";
    private static final String NATIVE_ROUTE =
            "appeng/me/service/helpers/NetworkCraftingProviders$CraftingProviderList";
    private static final String NATIVE_ROUTE_CLASS = NATIVE_ROUTE.replace('/', '.');
    private static final String COUNTED_OWNER = "ae2_crafting_optimizer.mixins.json:CountedProviderListMixin";
    private static final Set<String> ROUTE_OWNERS = Set.of(COUNTED_OWNER,
            "ae2_crafting_optimizer.mixins.json:ProviderBulkMembershipMixin");
    private static final String ROUTE_ACCESS = BRIDGE + "$ProviderCycleAccess";
    private static final String FINISH = "aco$finishNonBatchWave";
    private static final String ITERATOR = "Ljava/util/Iterator;";
    private static final String CYCLE = "(Ljava/lang/Iterable;)" + ITERATOR;
    private static final StackWalker WAVES = StackWalker.getInstance();

    public interface Buffer {
        long aco$batchCapacity(IPatternDetails pattern);
        long aco$pushBatch(IPatternDetails pattern, KeyCounter[] single, long offered);
        Object aco$batchView();
    }

    public interface ProviderCycleAccess {
        boolean aco$finishNonBatchWave();
    }

    private GtThunderboltBridge() {}

    public static boolean install(ClassNode target) {
        if (!EXECUTOR.replace('.', '/').equals(target.name)) return false;
        InsnList body = null;
        MethodNode executor = null;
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
                executor = method;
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
        if (OrderedExecutionFeatures.craftingRequested() && OrderedExecutionFeatures.gtBufferBatchRequested()) {
            finishEmptyBatchRoute(executor, "batchIterator");
        }
        try {
            installAdvancedEntry(target);
        } catch (RuntimeException | LinkageError unavailable) {
            // The original provider selection rewrite is already installed and can still identify the caller.
        }
        return true;
    }

    private static void finishEmptyBatchRoute(MethodNode method, String bridge) {
        MethodInsnNode iterator = null;
        for (var instruction : method.instructions) {
            if (!(instruction instanceof MethodInsnNode providers) || providers.getOpcode() != Opcodes.INVOKEVIRTUAL
                    || !providers.owner.equals("appeng/me/service/CraftingService")
                    || !providers.name.equals("getProviders")
                    || !providers.desc.equals("(Lappeng/api/crafting/IPatternDetails;)Ljava/lang/Iterable;")) continue;
            if (!(nextOpcode(providers) instanceof VarInsnNode store) || store.getOpcode() != Opcodes.ASTORE
                    || !(nextOpcode(store) instanceof VarInsnNode load) || load.getOpcode() != Opcodes.ALOAD
                    || load.var != store.var || !(nextOpcode(load) instanceof MethodInsnNode call)
                    || call.getOpcode() != Opcodes.INVOKEINTERFACE || !call.owner.equals("java/lang/Iterable")
                    || !call.name.equals("iterator") || !call.desc.equals("()" + ITERATOR) || iterator != null) return;
            iterator = call;
        }
        if (iterator != null) method.instructions.set(iterator, new MethodInsnNode(Opcodes.INVOKESTATIC,
                BRIDGE, bridge, CYCLE, false));
    }

    /** Connects the exact registry class without changing normal provider selection or its public iterable. */
    public static boolean installProviderCycle(ClassNode target) {
        if (!NATIVE_ROUTE.equals(target.name) || target.interfaces.contains(ROUTE_ACCESS)
                || method(target, FINISH, "()Z") != null || !limitsToProviderCount(target)) return false;
        var replacements = new ArrayList<MethodInsnNode>(3);
        for (var name : new String[]{"<init>", "add", "remove"}) {
            var desc = name.equals("<init>") ? "()V" : "(Lappeng/api/networking/crafting/ICraftingProvider;)V";
            var method = method(target, name, desc);
            if (method == null || !method.tryCatchBlocks.isEmpty()) return false;
            MethodInsnNode factory = null;
            for (var instruction : method.instructions) {
                if (!(instruction instanceof MethodInsnNode call) || call.getOpcode() != Opcodes.INVOKESTATIC
                        || !call.owner.equals("com/google/common/collect/Iterators") || !call.name.equals("cycle")
                        || !call.desc.equals(CYCLE)) continue;
                if (factory != null || !(code(call, false) instanceof FieldInsnNode list)
                        || list.getOpcode() != Opcodes.GETFIELD || !list.owner.equals(NATIVE_ROUTE)
                        || !list.name.equals("providers") || !list.desc.equals("Ljava/util/List;")
                        || !(nextOpcode(call) instanceof FieldInsnNode cycle) || cycle.getOpcode() != Opcodes.PUTFIELD
                        || !cycle.owner.equals(NATIVE_ROUTE) || !cycle.name.equals("cycleIterator")
                        || !cycle.desc.equals(ITERATOR)) return false;
                factory = call;
            }
            if (factory == null) return false;
            replacements.add(factory);
        }
        for (var factory : replacements) {
            factory.owner = BRIDGE;
            factory.name = "newProviderCycle";
        }
        target.interfaces.add(ROUTE_ACCESS);
        var finish = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL | Opcodes.ACC_SYNTHETIC, FINISH, "()Z", null, null);
        finish.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
        finish.instructions.add(new FieldInsnNode(Opcodes.GETFIELD, NATIVE_ROUTE, "cycleIterator", ITERATOR));
        finish.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC, BRIDGE, "finishProviderCycle",
                "(" + ITERATOR + ")Z", false));
        finish.instructions.add(new InsnNode(Opcodes.IRETURN));
        finish.maxLocals = 1;
        finish.maxStack = 1;
        target.methods.add(finish);
        return true;
    }

    private static boolean limitsToProviderCount(ClassNode target) {
        var iterator = method(target, "iterator", "()" + ITERATOR);
        if (iterator == null || !iterator.tryCatchBlocks.isEmpty()) return false;
        var instructions = java.util.Arrays.stream(iterator.instructions.toArray())
                .filter(instruction -> instruction.getOpcode() >= 0).toList();
        return instructions.size() == 7
                && loadsThis(instructions.get(0)) && readsRouteField(instructions.get(1), "cycleIterator", ITERATOR)
                && loadsThis(instructions.get(2)) && readsRouteField(instructions.get(3), "providers", "Ljava/util/List;")
                && instructions.get(4) instanceof MethodInsnNode size && size.getOpcode() == Opcodes.INVOKEINTERFACE
                && size.owner.equals("java/util/List") && size.name.equals("size") && size.desc.equals("()I")
                && instructions.get(5) instanceof MethodInsnNode limit && limit.getOpcode() == Opcodes.INVOKESTATIC
                && limit.owner.equals("com/google/common/collect/Iterators") && limit.name.equals("limit")
                && limit.desc.equals("(" + ITERATOR + "I)" + ITERATOR)
                && instructions.get(6).getOpcode() == Opcodes.ARETURN;
    }

    private static boolean loadsThis(AbstractInsnNode instruction) {
        return instruction instanceof VarInsnNode var && var.getOpcode() == Opcodes.ALOAD && var.var == 0;
    }

    private static boolean readsRouteField(AbstractInsnNode instruction, String name, String descriptor) {
        return instruction instanceof FieldInsnNode field && field.getOpcode() == Opcodes.GETFIELD
                && field.owner.equals(NATIVE_ROUTE) && field.name.equals(name) && field.desc.equals(descriptor);
    }

    public static boolean hasProviderCycleOwners(String target) {
        if (!NATIVE_ROUTE_CLASS.equals(target.replace('/', '.'))) return false;
        var applied = ScopedTransformOwners.materialOwnersDuringApply(target);
        return applied.contains(COUNTED_OWNER) && ROUTE_OWNERS.containsAll(applied);
    }

    private static AbstractInsnNode nextOpcode(AbstractInsnNode node) {
        do { node = node.getNext(); } while (node != null && node.getOpcode() < 0);
        return node;
    }

    public static <T> Iterator<T> newProviderCycle(Iterable<T> source) {
        if ((OrderedExecutionFeatures.crafting() && OrderedExecutionFeatures.gtBufferBatchRequested()
                || OrderedExecutionFeatures.advancedCpuEmptyBatchCycleRequested())
                && source != null && source.getClass() == ArrayList.class
                && ProviderCycleOwner.VERIFIED && CycleSemantics.PINNED) {
            return new ThunderboltProviderCycle<>((ArrayList<T>) source, GtThunderboltBridge::canProvideBatch);
        }
        return Iterators.cycle(source);
    }

    public static boolean finishProviderCycle(Iterator<?> iterator) {
        return Api.TYPE != null && iterator instanceof ThunderboltProviderCycle<?> cycle && cycle.finishNonBatchWave();
    }

    public static Iterator<?> batchIterator(Iterable<?> providers) {
        if (providers instanceof ProviderCycleAccess route && OrderedExecutionFeatures.crafting()
                && OrderedExecutionFeatures.gtBufferBatchRequested()
                && providers.getClass().getName().equals(NATIVE_ROUTE_CLASS)
                && providers.getClass().getClassLoader() == IPatternDetails.class.getClassLoader()
                && ProviderCycleOwner.VERIFIED
                && route.aco$finishNonBatchWave()) return Collections.emptyIterator();
        return providers.iterator();
    }

    /** The ordinary CPU uses the same cycle without enabling GT bulk execution. */
    public static Iterator<?> advancedBatchIterator(Iterable<?> providers) {
        if (ACOConfig.nativeExecutionQueriesEnabled() && OrderedExecutionFeatures.advancedCpuEmptyBatchCycleRequested()
                && providers instanceof ProviderCycleAccess route && providers.getClass().getName().equals(NATIVE_ROUTE_CLASS)
                && providers.getClass().getClassLoader() == IPatternDetails.class.getClassLoader() && ProviderCycleOwner.VERIFIED
                && route.aco$finishNonBatchWave()) {
            InfinityRefreshTrace.count("craft.ordinaryCpuEmptyCycleSkipped", 1);
            return Collections.emptyIterator();
        }
        return providers.iterator();
    }

    private static boolean canProvideBatch(Object provider) {
        return provider instanceof Buffer || Api.TYPE.isInstance(provider)
                || provider != null && !(provider instanceof ICraftingProvider);
    }

    private static final class ProviderCycleOwner {
        private static final boolean VERIFIED =
                ScopedTransformOwners.matchesWovenDefinition(NATIVE_ROUTE_CLASS, ROUTE_OWNERS);
    }

    public static boolean providerCursorExhausted(Iterator<?> cursor) {
        var type = cursor.getClass();
        return type.getName().equals("com.google.common.collect.Iterators$7")
                && type.getClassLoader() == Iterators.class.getClassLoader()
                && RefillLimit.exhausted(cursor);
    }

    private record RefillLimit(java.lang.reflect.Field count, java.lang.reflect.Field limit) {
        private static final RefillLimit FIELDS = resolve();

        private static RefillLimit resolve() {
            if (!CycleSemantics.PINNED) return null;
            try {
                var type = Class.forName("com.google.common.collect.Iterators$7", false, Iterators.class.getClassLoader());
                var count = type.getDeclaredField("count");
                var limit = type.getDeclaredField("val$limitSize");
                return count.trySetAccessible() && limit.trySetAccessible() ? new RefillLimit(count, limit) : null;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return null;
            }
        }

        private static boolean exhausted(Iterator<?> cursor) {
            if (FIELDS == null) return false;
            try {
                // At the limit, Guava's native hasNext does not call its delegate.
                return FIELDS.count.getInt(cursor) >= FIELDS.limit.getInt(cursor);
            } catch (IllegalAccessException unavailable) {
                return false;
            }
        }
    }

    private static final class CycleSemantics {
        private static final boolean PINNED = matches("Iterators.class",
                "c3613bba9207652b3a251fdc3006aad4e541dde253e6b97d9bbe8130a15b13f4")
                && matches("Iterators$2.class", "4f36d866a7d9096af09fa18fe983ea829b5117412bb0b67ae59a04d687440143")
                && matches("Iterators$7.class", "cda9ff59365f0cf1353c71ee2faa501bf6abc1871ec5280e4a9c5116584870b3");

        private static boolean matches(String resource, String expected) {
            try (var bytes = Iterators.class.getResourceAsStream(resource)) {
                return bytes != null && expected.equals(HexFormat.of().formatHex(
                        MessageDigest.getInstance("SHA-256").digest(bytes.readAllBytes())));
            } catch (java.io.IOException | java.security.NoSuchAlgorithmException | RuntimeException | LinkageError unavailable) {
                return false;
            }
        }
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
                if (OrderedExecutionFeatures.advancedCpuOrdinaryFirstRequested()) bindOrdinaryCpuProbe(method);
                if (OrderedExecutionFeatures.advancedCpuEmptyBatchCycleRequested()) {
                    finishEmptyBatchRoute(method, "advancedBatchIterator");
                }
                if (useGtBufferPath()) {
                    for (var copy : copies) bindBulkExtract(copy);
                }
                target.methods.addAll(copies);
                return;
            }
            forward.name = ADVANCED_RUN;
            descriptor = forward.desc;
        }
    }

    /** Tests the registered route without consuming its native provider cursor. */
    private static void bindOrdinaryCpuProbe(MethodNode method) {
        var arguments = Type.getArgumentTypes(method.desc);
        if (arguments.length < 3 || !arguments[2].equals(Type.getObjectType(CRAFTING_SERVICE))) return;
        MethodInsnNode scan = null;
        for (var instruction : method.instructions) {
            if (instruction instanceof MethodInsnNode call && call.getOpcode() == Opcodes.INVOKESTATIC
                    && SHARED_INPUTS.equals(call.owner) && "hasSharedInputs".equals(call.name)
                    && SHARED_INPUT_DESC.equals(call.desc)) {
                if (scan != null) return;
                scan = call;
            }
        }
        if (scan == null) return;
        var bootstrap = new Handle(Opcodes.H_INVOKESTATIC, BRIDGE, "linkOrdinaryCpuProbe", LINK, false);
        method.instructions.insertBefore(scan, new VarInsnNode(Opcodes.ALOAD, 2));
        method.instructions.set(scan, new InvokeDynamicInsnNode(scan.name,
                "(Lappeng/api/crafting/IPatternDetails;L" + CRAFTING_SERVICE + ";)Z", bootstrap,
                Type.getObjectType(SHARED_INPUTS)));
        method.maxStack++;
    }

    public static CallSite linkOrdinaryCpuProbe(MethodHandles.Lookup caller, String name, MethodType type,
            Class<?> sharedInputs) throws NoSuchMethodException, IllegalAccessException {
        var original = MethodHandles.dropArguments(caller.findStatic(sharedInputs, name, type.dropParameterTypes(1, 2)),
                1, type.parameterType(1));
        if (!EXECUTOR.equals(caller.lookupClass().getName()) || !ownsBulkSharedInputs()) {
            return new ConstantCallSite(original);
        }
        var missing = MethodHandles.lookup().findStatic(GtThunderboltBridge.class, "advancedCpuHasNoBatchRoute", type);
        var noSharedInputs = MethodHandles.dropArguments(MethodHandles.constant(boolean.class, false), 0,
                type.parameterList());
        return new ConstantCallSite(MethodHandles.guardWithTest(missing, noSharedInputs, original));
    }

    private static boolean advancedCpuHasNoBatchRoute(IPatternDetails pattern, CraftingService service) {
        // A derived lookup pattern may route to an entirely different provider list.
        if (!ACOConfig.nativeExecutionQueriesEnabled() || Api.TYPE == null || pattern == null
                || Api.LOOKUP_PATTERN == null || Api.LOOKUP_PATTERN.isInstance(pattern)
                || service == null || service.getClass() != CraftingService.class) return false;
        var type = pattern.getClass();
        if (type != AECraftingPattern.class && type != AEProcessingPattern.class
                && !ProcessingExecutionProgram.supportsPattern(pattern)) return false;
        var providers = service.getProviders(pattern);
        boolean absent = providers == Collections.<ICraftingProvider>emptyList()
                || providers instanceof BulkProviderMembershipAccess membership
                    && membership.aco$hasNoBulkProvider(Api.TYPE)
                    && (!useGtBufferPath() || membership.aco$hasNoBulkProvider(Buffer.class));
        if (absent) InfinityRefreshTrace.count("craft.ordinaryCpuProbeSkipped", 1);
        return absent;
    }

    private static void bindBulkExtract(MethodNode method) {
        var bootstrap = new Handle(Opcodes.H_INVOKESTATIC, BRIDGE, "linkBulkExtract", LINK, false);
        for (var instruction : method.instructions.toArray()) {
            if (instruction instanceof MethodInsnNode call && call.getOpcode() == Opcodes.INVOKESTATIC && !call.itf
                    && HELPER.equals(call.owner) && "bulkExtract".equals(call.name) && BULK.equals(call.desc)) {
                method.instructions.set(call, new InvokeDynamicInsnNode(call.name, call.desc, bootstrap,
                        Type.getObjectType(HELPER)));
            }
        }
    }

    public static CallSite linkBulkExtract(MethodHandles.Lookup caller, String name, MethodType type, Class<?> helper)
            throws NoSuchMethodException, IllegalAccessException {
        var original = caller.findStatic(helper, name, type);
        if (!EXECUTOR.equals(caller.lookupClass().getName()) || !type.toMethodDescriptorString().equals(BULK)
                || !pinnedBulkClass(HELPER, "be1761b296763640d1f6af8d3aff6781d8c80b6f7ea61f856e56732deccbed6f")
                || !pinnedBulkClass(HELPER + "$BulkResult", "bca3450f087a962e224fc75e3de3b12ae62246ab4097b6d04a6bac46bac61b8a")
                || !ownsBulkSharedInputs()) return new ConstantCallSite(original);
        try {
            var combined = caller.findStatic(helper, name, type.dropParameterTypes(5, 6));
            var owned = MethodHandles.lookup().findStatic(GtThunderboltBridge.class, "bulkOwned",
                    MethodType.methodType(boolean.class, Object.class, Object.class, long.class))
                    .asType(type.dropParameterTypes(3, 6).changeReturnType(boolean.class));
            return new ConstantCallSite(MethodHandles.guardWithTest(owned,
                    MethodHandles.dropArguments(combined, 5, type.parameterType(5)), original));
        } catch (NoSuchMethodException | IllegalAccessException unavailable) {
            return new ConstantCallSite(original);
        }
    }

    private static boolean pinnedBulkClass(String type, String sha) {
        return OptionalAddonMixinContracts.matchesClass("thunderbolt", type + ".class", sha)
                && ScopedTransformOwners.matchesPhysical(type.replace('/', '.'), Set.of(), Set.of());
    }

    private static boolean ownsBulkSharedInputs() {
        String type = "com/moakiee/thunderbolt/core/crafting/batch/SharedBatchInputs";
        return OptionalAddonMixinContracts.matchesClass("thunderbolt", type + ".class",
                    "fcbdba55a7efff10f7e100a032683c49af146af7772f173b04c72cd6b6230415")
                && (ScopedTransformOwners.matchesPhysical(type.replace('/', '.'), Set.of(), Set.of())
                    || ScopedTransformOwners.matchesSingleWovenMixin(type.replace('/', '.'),
                        "ae2_crafting_optimizer.mixins.json:ThunderboltSharedInputScanMixin"));
    }

    public static boolean bulkOwned(Object pattern, Object inventory, long copies) {
        if (copies < 2 || !(pattern instanceof IPatternDetails details) || inventory == null
                || inventory.getClass() != ListCraftingInventory.class
                || inventory instanceof ExactCraftingInventoryAccess exact && exact.aco$hasExactCounts()
                || !(inventory instanceof CraftingInputReadiness.Inventory access)) return false;
        var readiness = access.aco$readiness();
        return readiness != null && readiness.canCombineBatchDebits(details, (ListCraftingInventory) inventory, copies);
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
        if (!useGtBufferPath()
                || !(provider instanceof Buffer buffer) || !inAdvancedWave()) return null;
        return viewCandidate(buffer);
    }

    public static Object advancedCandidate(Object provider) {
        if (Api.TYPE == null) return null;
        if (Api.TYPE.isInstance(provider)) return provider;
        return useGtBufferPath() && provider instanceof Buffer buffer
                ? viewCandidate(buffer) : null;
    }

    private static boolean useGtBufferPath() {
        // The normal AdvancedAE wave already used this bridge before ordered crafting existed.
        return !OrderedExecutionFeatures.craftingRequested() || OrderedExecutionFeatures.gtBufferBatchRequested();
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
        private static final Class<?> TYPE = load(API.replace('/', '.'));
        private static final Class<?> LOOKUP_PATTERN = load(PATTERN_LOOKUP);
        private static Class<?> load(String name) {
            try {
                return Class.forName(name, false, GtThunderboltBridge.class.getClassLoader());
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
