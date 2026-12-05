package com.syaru.ae2craftingoptimizer.integration;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

/** Only the capability lookup and its installed ejection hook determine whether the native lookup can be omitted. */
public final class ForgeCapabilityLookupWitness {
    private static final String LOOKUP = "getCapability(Lnet/minecraftforge/common/capabilities/Capability;"
            + "Lnet/minecraft/core/Direction;)Lnet/minecraftforge/common/util/LazyOptional;";
    private static final String DISPATCHER = "getCapabilities()Lnet/minecraftforge/common/capabilities/CapabilityDispatcher;";
    private static final String HOOK = "$thunderbolt$interceptEjectCapability";
    private static final String WOVEN_EJECT = "b6d2cea5914c3bb78975dd8816c576120ccb83f6e4f72e8ac049f68132477ec1";
    private static final String EJECT_INDEX = "com/moakiee/thunderbolt/core/eject/EjectEndpointIndex";
    private static final Set<String> LOOKUPS = Set.of(LOOKUP, DISPATCHER);
    private static volatile String installed = "";
    private static volatile boolean nativeEjectIndex;
    private static volatile boolean modernDispatcher;

    private ForgeCapabilityLookupWitness() {}

    public static void observe(ClassNode target) {
        if (EJECT_INDEX.equals(target.name)) {
            nativeEjectIndex = unchangedEjectIndex(target);
            return;
        }
        if ("net/minecraftforge/common/capabilities/CapabilityDispatcher".equals(target.name)) {
            modernDispatcher = forwardsToModernDispatcher(target);
            return;
        }
        installed = digest(target);
        if (Integer.getInteger("aco.measure.infinityRefreshTraceTicks", 0) > 0) {
            org.apache.logging.log4j.LogManager.getLogger("ACO").info("Direct push Forge capability lookup {}", installed);
        }
    }

    static boolean verifiedEjectRoute() { return WOVEN_EJECT.equals(installed); }
    static boolean verifiedEjectIndex() { return nativeEjectIndex; }
    static boolean verifiedModernDispatcher() { return modernDispatcher; }

    private static boolean unchangedEjectIndex(ClassNode woven) {
        try {
            var physical = new ClassNode();
            new ClassReader(OptionalAddonMixinContracts.classBytes("thunderbolt", EJECT_INDEX + ".class")).accept(
                    physical, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            var methods = List.of("isEmpty()Z");
            var known = ProviderRouteOwnership.digest(physical, methods);
            return !known.isEmpty() && known.equals(ProviderRouteOwnership.digest(woven, methods));
        } catch (IOException | RuntimeException | LinkageError unavailable) {
            return false;
        }
    }

    private static boolean forwardsToModernDispatcher(ClassNode target) {
        for (var method : target.methods) {
            if (!(method.name + method.desc).equals(LOOKUP) || !method.tryCatchBlocks.isEmpty()) continue;
            var body = Arrays.stream(method.instructions.toArray()).filter(insn -> insn.getOpcode() >= 0).toList();
            return body.size() == 6
                    && load(body.get(0), 0)
                    && body.get(1) instanceof FieldInsnNode field && field.getOpcode() == Opcodes.GETFIELD
                    && field.owner.equals(target.name) && field.name.equals("mfix$turboDispatcher")
                    && field.desc.equals("Lnet/minecraftforge/common/capabilities/ICapabilityProvider;")
                    && load(body.get(2), 1) && load(body.get(3), 2)
                    && body.get(4) instanceof MethodInsnNode call && call.getOpcode() == Opcodes.INVOKEINTERFACE
                    && call.owner.equals("net/minecraftforge/common/capabilities/ICapabilityProvider")
                    && (call.name + call.desc).equals(LOOKUP) && body.get(5).getOpcode() == Opcodes.ARETURN;
        }
        return false;
    }

    private static boolean load(org.objectweb.asm.tree.AbstractInsnNode instruction, int slot) {
        return instruction instanceof VarInsnNode var && var.getOpcode() == Opcodes.ALOAD && var.var == slot;
    }

    static String digest(ClassNode target) {
        var projection = new ClassNode();
        projection.visit(target.version, target.access, target.name, null, target.superName, null);
        for (var method : target.methods) {
            if (LOOKUPS.contains(method.name + method.desc) || method.name.endsWith(HOOK)) {
                var copy = new MethodNode(method.access, method.name, method.desc, method.signature,
                        method.exceptions.toArray(String[]::new));
                method.accept(copy);
                copy.parameters = null;
                projection.methods.add(copy);
            }
        }
        return projection.methods.size() == 3 ? ProviderLookupWitness.digest(projection) : "";
    }
}
