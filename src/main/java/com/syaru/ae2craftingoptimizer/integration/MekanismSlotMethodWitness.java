package com.syaru.ae2craftingoptimizer.integration;

import java.io.IOException;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LookupSwitchInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TableSwitchInsnNode;

/** Compare the live-reader contract with the installed BasicInventorySlot. */
public final class MekanismSlotMethodWitness {
    private static final String INSERT = "(Lnet/minecraft/world/item/ItemStack;Lmekanism/api/Action;"
            + "Lmekanism/api/AutomationType;)Lnet/minecraft/world/item/ItemStack;";
    private static final Set<String> METHODS = Set.of("insertItem" + INSERT,
            "isItemValid(Lnet/minecraft/world/item/ItemStack;)Z");
    private static volatile boolean observed;

    private MekanismSlotMethodWitness() {}

    public static void observe(ClassNode woven) {
        if (!Boolean.getBoolean("aco.measure.directPushRouter")) return;
        try {
            var physical = new ClassNode();
            var bytes = OptionalAddonMixinContracts.classBytes("mekanism", woven.name + ".class");
            new ClassReader(bytes).accept(physical, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            var expected = digest(physical);
            observed = !expected.isEmpty() && expected.equals(digest(woven));
        } catch (IOException | RuntimeException | LinkageError unavailable) {
            observed = false;
        }
        if (Integer.getInteger("aco.measure.infinityRefreshTraceTicks", 0) > 0) {
            org.apache.logging.log4j.LogManager.getLogger("ACO").info("Direct push item slot methods verified={}", observed);
        }
    }

    public static boolean verified() { return observed; }

    private static String digest(ClassNode owner) {
        var projection = new ClassNode();
        projection.visit(owner.version, owner.access, owner.name, null, owner.superName, null);
        for (var method : owner.methods) {
            if (!METHODS.contains(method.name + method.desc)) continue;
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
            copy.localVariables = null;
            projection.methods.add(copy);
        }
        return projection.methods.size() == METHODS.size() ? ProviderLookupWitness.digest(projection) : "";
    }
}
