package com.syaru.ae2craftingoptimizer.integration;

import java.io.IOException;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.LookupSwitchInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TableSwitchInsnNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

/** Compares the machine's live-reader contract with its installed slot and tank methods. */
public final class MekanismSlotMethodWitness {
    private static final String CALLBACK = "org/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable";
    private static final String MERGED = "Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;";
    private static final String STACK = "net/minecraft/world/item/ItemStack";
    private static final String CHEMICAL = "mekanism/api/chemical/ChemicalStack";

    private enum Port {
        ITEM(STACK, "insertItem", "isItemValid", "BasicInventorySlotMixin", "onInsertItemFast",
                "6e7f6a8488c67a93faaf4fa534ad46730bc50a01eb277c985383e31ddc9b7160"),
        TANK(CHEMICAL, "insert", "isValid", "BasicChemicalTankMixin", "onInsertFast",
                "0d7df6563b95172a3c15f7171d8ab8234d499f17c5b2203c43c9afdf190510d6");

        final String stack, insert, mixin, handler, hash;
        final Set<String> methods;
        volatile int observed;

        Port(String stack, String insert, String valid, String mixin, String handler, String hash) {
            this.stack = stack;
            this.insert = insert;
            this.mixin = "com.mekanismoptimizer.mixin." + mixin;
            this.handler = handler;
            this.hash = hash;
            methods = Set.of(insert + "(L" + stack + ";Lmekanism/api/Action;Lmekanism/api/AutomationType;)L" + stack + ";",
                    valid + "(L" + stack + ";)Z");
        }
    }

    private MekanismSlotMethodWitness() {}

    public static void observe(ClassNode woven) {
        if (!Boolean.getBoolean("aco.measure.directPushRouter")) return;
        var port = woven.name.equals("mekanism/api/chemical/BasicChemicalTank") ? Port.TANK : Port.ITEM;
        try {
            var physical = new ClassNode();
            var bytes = OptionalAddonMixinContracts.classBytes("mekanism", woven.name + ".class");
            new ClassReader(bytes).accept(physical, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            var expected = digest(physical, null, port);
            port.observed = !expected.isEmpty() && expected.equals(digest(woven, null, port)) ? 1 : 0;
            if (port.observed == 0 && !expected.isEmpty()) {
                var hook = optimizerHook(woven, port);
                if (hook != null && expected.equals(digest(woven, hook, port))) port.observed = 2;
            }
        } catch (IOException | RuntimeException | LinkageError unavailable) {
            port.observed = 0;
        }
        if (Integer.getInteger("aco.measure.infinityRefreshTraceTicks", 0) > 0) {
            org.apache.logging.log4j.LogManager.getLogger("ACO").info("Direct push {} contract={}", port,
                    switch (port.observed) { case 1 -> "native"; case 2 -> "mekanism_optimizer"; default -> "unverified"; });
        }
    }

    public static boolean verified() { return Port.ITEM.observed != 0; }
    public static boolean usesOptimizer() { return Port.ITEM.observed == 2; }
    public static boolean verifiedTank() { return Port.TANK.observed != 0; }
    public static boolean usesTankOptimizer() { return Port.TANK.observed == 2; }

    private static MethodNode optimizerHook(ClassNode woven, Port port) throws IOException {
        String path = port.mixin.replace('.', '/') + ".class";
        if (!OptionalAddonMixinContracts.matchesClass("mekanism_optimizer", path, port.hash)) return null;
        var physical = new ClassNode();
        new ClassReader(OptionalAddonMixinContracts.classBytes("mekanism_optimizer", path)).accept(
                physical, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        var source = physical.methods.stream().filter(method -> method.name.equals(port.handler)).findFirst().orElse(null);
        if (source == null) return null;
        for (var method : woven.methods) {
            if (!method.name.endsWith("$" + port.handler) || !method.desc.equals(source.desc)
                    || method.visibleAnnotations == null) continue;
            for (var annotation : method.visibleAnnotations) {
                if (annotation.desc.equals(MERGED) && annotation.values != null) {
                    int key = annotation.values.indexOf("mixin");
                    if (key >= 0 && key + 1 < annotation.values.size() && port.mixin.equals(annotation.values.get(key + 1))) {
                        var moved = new MethodNode(source.access, method.name, source.desc, source.signature, null);
                        source.accept(new org.objectweb.asm.commons.MethodRemapper(moved, new org.objectweb.asm.commons.Remapper() {
                            @Override public String map(String owner) {
                                return owner.equals(physical.name) ? woven.name : owner;
                            }
                        }));
                        if (methodDigest(woven, moved).equals(methodDigest(woven, method))) return method;
                    }
                }
            }
        }
        return null;
    }

    private static String methodDigest(ClassNode owner, MethodNode method) {
        var projection = projection(owner);
        var body = body(method);
        body.access &= ~Opcodes.ACC_SYNTHETIC;
        body.signature = null;
        body.visibleAnnotations = null;
        body.invisibleAnnotations = null;
        projection.methods.add(body);
        return ProviderLookupWitness.digest(projection);
    }

    private static ClassNode projection(ClassNode owner) {
        var projection = new ClassNode();
        projection.visit(owner.version, owner.access, owner.name, null, owner.superName, null);
        return projection;
    }

    private static String digest(ClassNode owner, MethodNode hook, Port port) {
        var projection = projection(owner);
        for (var method : owner.methods) {
            if (!port.methods.contains(method.name + method.desc)) continue;
            var copy = body(method);
            if (hook != null && method.name.equals(port.insert)) {
                if (!removeOptimizerEntry(owner.name, copy, hook, port)) return "";
                copy = body(copy);
            }
            projection.methods.add(copy);
        }
        return projection.methods.size() == port.methods.size() ? ProviderLookupWitness.digest(projection) : "";
    }

    private static MethodNode body(MethodNode method) {
        var copy = new MethodNode(method.access, method.name, method.desc, method.signature,
                method.exceptions.toArray(String[]::new));
        method.accept(copy);
        var labels = Collections.newSetFromMap(new IdentityHashMap<LabelNode, Boolean>());
        for (var instruction : copy.instructions) {
            if (instruction instanceof JumpInsnNode jump) labels.add(jump.label);
            if (instruction instanceof TableSwitchInsnNode table) {
                labels.add(table.dflt);
                labels.addAll(table.labels);
            }
            if (instruction instanceof LookupSwitchInsnNode lookup) {
                labels.add(lookup.dflt);
                labels.addAll(lookup.labels);
            }
        }
        for (var handler : copy.tryCatchBlocks) labels.addAll(List.of(handler.start, handler.end, handler.handler));
        for (var instruction : copy.instructions.toArray()) {
            if (instruction.getOpcode() < 0 && !labels.contains(instruction)) copy.instructions.remove(instruction);
        }
        copy.parameters = null;
        copy.localVariables = null;
        return copy;
    }

    private static boolean removeOptimizerEntry(String owner, MethodNode insert, MethodNode hook, Port port) {
        var insn = insert.instructions.toArray();
        if (insn.length <= 19 || !(insn[0] instanceof TypeInsnNode allocation)
                || allocation.getOpcode() != Opcodes.NEW || !allocation.desc.equals(CALLBACK)
                || insn[1].getOpcode() != Opcodes.DUP || !(insn[2] instanceof LdcInsnNode name)
                || !port.insert.equals(name.cst) || insn[3].getOpcode() != Opcodes.ICONST_1
                || !call(insn[4], CALLBACK, "<init>", "(Ljava/lang/String;Z)V")
                || !(insn[5] instanceof VarInsnNode callback) || callback.getOpcode() != Opcodes.ASTORE
                || callback.var < 4 || !load(insn[6], 0) || !load(insn[7], 1) || !load(insn[8], 2)
                || !load(insn[9], 3) || !load(insn[10], callback.var)
                || !call(insn[11], owner, hook.name, hook.desc) || !load(insn[12], callback.var)
                || !call(insn[13], CALLBACK, "isCancelled", "()Z") || !(insn[14] instanceof JumpInsnNode jump)
                || jump.getOpcode() != Opcodes.IFEQ || jump.label != insn[19] || !load(insn[15], callback.var)
                || !call(insn[16], CALLBACK, "getReturnValue", "()Ljava/lang/Object;")
                || !(insn[17] instanceof TypeInsnNode cast) || cast.getOpcode() != Opcodes.CHECKCAST
                || !cast.desc.equals(port.stack) || insn[18].getOpcode() != Opcodes.ARETURN) return false;
        for (int i = 0; i < 19; i++) insert.instructions.remove(insn[i]);
        return true;
    }

    private static boolean load(AbstractInsnNode node, int index) {
        return node instanceof VarInsnNode var && var.getOpcode() == Opcodes.ALOAD && var.var == index;
    }

    private static boolean call(AbstractInsnNode node, String owner, String name, String desc) {
        return node instanceof MethodInsnNode call && call.getOpcode() != Opcodes.INVOKESTATIC
                && call.owner.equals(owner) && call.name.equals(name) && call.desc.equals(desc);
    }
}
