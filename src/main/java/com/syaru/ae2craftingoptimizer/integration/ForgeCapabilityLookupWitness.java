package com.syaru.ae2craftingoptimizer.integration;

import java.io.IOException;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import net.minecraftforge.common.capabilities.Capability;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

/** Only the capability lookup and its installed ejection hook determine whether the native lookup can be omitted. */
public final class ForgeCapabilityLookupWitness {
    private static final String LOOKUP = "getCapability(Lnet/minecraftforge/common/capabilities/Capability;"
            + "Lnet/minecraft/core/Direction;)Lnet/minecraftforge/common/util/LazyOptional;";
    private static final String DISPATCHER = "getCapabilities()Lnet/minecraftforge/common/capabilities/CapabilityDispatcher;";
    private static final String HOOK = "$thunderbolt$interceptEjectCapability";
    private static final String EJECT_INDEX = "com/moakiee/thunderbolt/core/eject/EjectEndpointIndex";
    private static final String CALLBACK = "org/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable";
    private static final String LAZY_OPTIONAL = "net/minecraftforge/common/util/LazyOptional";
    private static final String TILE = "net/minecraft/world/level/block/entity/BlockEntity";
    private static final Set<String> LOOKUPS = Set.of(LOOKUP, DISPATCHER);
    private static volatile boolean installed;
    private static volatile boolean nativeEjectIndex;
    private static volatile boolean modernDispatcher;
    private static volatile boolean aeExternalStorageProvider;
    private static volatile boolean fabricTransferProvider;
    private static volatile boolean gtEnergyProvider;
    private static volatile boolean appFluxEnergyProvider;
    private static volatile boolean appMekChemicalProvider;
    static final String INTEGRATED_RECIPE =
            "org.cyclops.integratedmekanism.capability.recipehandler.MekanismCapabilityLoader$3$1";
    private static volatile boolean integratedRecipeProvider;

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
        if ("appeng/init/InitCapabilities$1".equals(target.name)) {
            aeExternalStorageProvider = unchangedExternalStorageProvider(target, "ae2");
            return;
        }
        if ("net/fabricmc/fabric/impl/transfer/compat/TransferApiForgeCompat$1".equals(target.name)) {
            fabricTransferProvider = unchangedExternalStorageProvider(target, "fabric_transfer_api_v1");
            return;
        }
        if ("com/gregtechceu/gtceu/api/capability/compat/EUToFEProvider".equals(target.name)) {
            gtEnergyProvider = unchangedExternalStorageProvider(target, "gtceu");
            return;
        }
        if ("com/glodblock/github/appflux/AppFlux$1".equals(target.name)) {
            appFluxEnergyProvider = unchangedExternalStorageProvider(target, "appflux");
            return;
        }
        if ("me/ramidzkh/mekae2/AppliedMekanistics$1".equals(target.name)) {
            appMekChemicalProvider = unchangedExternalStorageProvider(target, "appmek");
            return;
        }
        if (INTEGRATED_RECIPE.replace('.', '/').equals(target.name)) {
            integratedRecipeProvider = unchangedExternalStorageProvider(target, "integratedmekanism");
            return;
        }
        installed = provesEjectLookup(target);
        if (Integer.getInteger("aco.measure.infinityRefreshTraceTicks", 0) > 0) {
            org.apache.logging.log4j.LogManager.getLogger("ACO").info("Direct push Forge capability lookup {}", installed);
        }
    }

    static boolean verifiedEjectRoute() { return installed; }
    static boolean verifiedEjectIndex() { return nativeEjectIndex; }
    static boolean verifiedModernDispatcher() { return modernDispatcher; }
    static boolean excludesAeCraftingPriorities(String providerName, Capability<?> queried) {
        return switch (providerName) {
            case "appeng.init.InitCapabilities$1" -> aeExternalStorageProvider;
            case "net.fabricmc.fabric.impl.transfer.compat.TransferApiForgeCompat$1" -> fabricTransferProvider;
            case "com.gregtechceu.gtceu.api.capability.compat.EUToFEProvider" -> gtEnergyProvider;
            case "com.glodblock.github.appflux.AppFlux$1" -> appFluxEnergyProvider;
            case "me.ramidzkh.mekae2.AppliedMekanistics$1" -> appMekChemicalProvider;
            case INTEGRATED_RECIPE -> integratedRecipeProvider && RecipeHandlerCapability.CAPABILITY != null
                    && RecipeHandlerCapability.CAPABILITY.get() != queried;
            default -> false;
        };
    }

    /** The native attachment returns empty before looking up a recipe for every other capability. */
    private static final class RecipeHandlerCapability {
        private static final VarHandle CAPABILITY = lookup();

        private static VarHandle lookup() {
            try {
                var config = Class.forName("org.cyclops.commoncapabilities.capability.recipehandler.RecipeHandlerConfig",
                        false, ForgeCapabilityLookupWitness.class.getClassLoader());
                return MethodHandles.publicLookup().findStaticVarHandle(config, "CAPABILITY", Capability.class);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return null;
            }
        }
    }

    private static boolean unchangedExternalStorageProvider(ClassNode woven, String mod) {
        try {
            var physical = new ClassNode();
            new ClassReader(OptionalAddonMixinContracts.classBytes(mod, woven.name + ".class"))
                    .accept(physical, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            var methods = List.of(LOOKUP);
            var expected = ProviderRouteOwnership.digest(physical, methods);
            return !expected.isEmpty() && expected.equals(ProviderRouteOwnership.digest(woven, methods));
        } catch (IOException | RuntimeException | LinkageError unavailable) {
            return false;
        }
    }

    private static boolean unchangedEjectIndex(ClassNode woven) {
        for (var method : woven.methods) {
            if (!(method.name + method.desc).equals("isEmpty()Z") || !method.tryCatchBlocks.isEmpty()) continue;
            var body = code(method);
            return body.size() == 4 && load(body.get(0), 0)
                    && body.get(1) instanceof FieldInsnNode map && map.getOpcode() == Opcodes.GETFIELD
                    && map.owner.equals(EJECT_INDEX) && map.name.equals("registrations") && map.desc.equals("Ljava/util/Map;")
                    && call(body.get(2), "java/util/Map", "isEmpty", "()Z")
                    && body.get(3).getOpcode() == Opcodes.IRETURN;
        }
        return false;
    }

    private static boolean forwardsToModernDispatcher(ClassNode target) {
        for (var method : target.methods) {
            if (!(method.name + method.desc).equals(LOOKUP) || !method.tryCatchBlocks.isEmpty()) continue;
            var body = code(method);
            return usesOriginalProviders(target) && body.size() == 6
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

    private static boolean usesOriginalProviders(ClassNode target) {
        for (var candidate : target.methods) {
            if (!candidate.name.endsWith("$createTurboDispatcher") || !candidate.tryCatchBlocks.isEmpty()) continue;
            var body = code(candidate);
            if (body.size() != 6 || !load(body.get(0), 0) || !load(body.get(1), 0)
                    || !(body.get(2) instanceof FieldInsnNode input) || input.getOpcode() != Opcodes.GETFIELD
                    || !input.owner.equals(target.name) || !input.name.equals("caps")
                    || !(body.get(3) instanceof MethodInsnNode generator) || generator.getOpcode() != Opcodes.INVOKESTATIC
                    || !generator.owner.equals("org/embeddedt/modernfix/forge/capability/CapabilityProviderDispatcherGenerator")
                    || !generator.name.equals("getOrGenerateDispatcher")
                    || !generator.desc.equals("([Lnet/minecraftforge/common/capabilities/ICapabilityProvider;)"
                        + "Lnet/minecraftforge/common/capabilities/ICapabilityProvider;")
                    || !(body.get(4) instanceof FieldInsnNode output) || output.getOpcode() != Opcodes.PUTFIELD
                    || !output.owner.equals(target.name) || !output.name.equals("mfix$turboDispatcher")) continue;
            if (body.get(5).getOpcode() != Opcodes.RETURN) return false;
            return target.methods.stream().filter(method -> method != candidate).flatMap(method -> code(method).stream())
                    .noneMatch(instruction -> instruction instanceof FieldInsnNode field && field.getOpcode() == Opcodes.PUTFIELD
                            && field.owner.equals(target.name) && field.name.equals("mfix$turboDispatcher"));
        }
        return false;
    }

    private static boolean load(AbstractInsnNode instruction, int slot) {
        return instruction instanceof VarInsnNode var && var.getOpcode() == Opcodes.ALOAD && var.var == slot;
    }

    private static boolean provesEjectLookup(ClassNode target) {
        var lookup = target.methods.stream().filter(m -> (m.name + m.desc).equals(LOOKUP)).findFirst().orElse(null);
        var hook = target.methods.stream().filter(m -> m.name.endsWith(HOOK)).findFirst().orElse(null);
        if (lookup == null || hook == null || !exitsBeforeEjectionWithEmptyIndex(hook)) return false;
        var nativeBody = new MethodNode(lookup.access, lookup.name, lookup.desc, lookup.signature, null);
        lookup.accept(nativeBody);
        if (!removeEjectCallback(target.name, nativeBody, hook)) return false;
        var projection = new ClassNode();
        projection.methods.add(nativeBody);
        for (var method : target.methods) {
            if ((method.name + method.desc).equals(DISPATCHER)) projection.methods.add(method);
        }
        try {
            var physical = new ClassNode();
            new ClassReader(OptionalAddonMixinContracts.classBytes("forge", target.name + ".class"))
                    .accept(physical, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            var expected = ProviderRouteOwnership.digest(physical, List.copyOf(LOOKUPS));
            return !expected.isEmpty() && expected.equals(ProviderRouteOwnership.digest(projection, List.copyOf(LOOKUPS)));
        } catch (IOException | RuntimeException | LinkageError unavailable) {
            return false;
        }
    }

    private static boolean exitsBeforeEjectionWithEmptyIndex(MethodNode hook) {
        var body = code(hook);
        if (body.size() <= 13) return false;
        int guard = hook.instructions.indexOf(body.get(12));
        return hook.tryCatchBlocks.stream().noneMatch(handler -> hook.instructions.indexOf(handler.start) <= guard)
                && load(body.get(0), 0) && stored(body.get(1), 5) && load(body.get(2), 5)
                && type(body.get(3), Opcodes.INSTANCEOF, TILE)
                && body.get(4) instanceof JumpInsnNode notTile && notTile.getOpcode() == Opcodes.IFEQ
                && nextCode(notTile.label) == body.get(9) && load(body.get(5), 5)
                && type(body.get(6), Opcodes.CHECKCAST, TILE) && stored(body.get(7), 4)
                && body.get(8) instanceof JumpInsnNode enter && enter.getOpcode() == Opcodes.GOTO
                && nextCode(enter.label) == body.get(10) && body.get(9).getOpcode() == Opcodes.RETURN
                && body.get(10) instanceof FieldInsnNode index && index.getOpcode() == Opcodes.GETSTATIC
                && index.owner.equals(EJECT_INDEX) && index.name.equals("INSTANCE")
                && index.desc.equals("L" + EJECT_INDEX + ";")
                && call(body.get(11), EJECT_INDEX, "isEmpty", "()Z")
                && body.get(12) instanceof JumpInsnNode empty && empty.getOpcode() == Opcodes.IFNE
                && nextCode(empty.label) != null && nextCode(empty.label).getOpcode() == Opcodes.RETURN;
    }

    private static boolean removeEjectCallback(String owner, MethodNode lookup, MethodNode hook) {
        var body = code(lookup);
        if (body.size() <= 18 || !type(body.get(0), Opcodes.NEW, CALLBACK)
                || body.get(1).getOpcode() != Opcodes.DUP || !(body.get(2) instanceof LdcInsnNode name)
                || !"getCapability".equals(name.cst) || body.get(3).getOpcode() != Opcodes.ICONST_1
                || !call(body.get(4), CALLBACK, "<init>", "(Ljava/lang/String;Z)V")
                || !(body.get(5) instanceof VarInsnNode local) || local.getOpcode() != Opcodes.ASTORE
                || local.var < 3 || !load(body.get(6), 0) || !load(body.get(7), 1) || !load(body.get(8), 2)
                || !load(body.get(9), local.var) || !call(body.get(10), owner, hook.name, hook.desc)
                || !load(body.get(11), local.var) || !call(body.get(12), CALLBACK, "isCancelled", "()Z")
                || !(body.get(13) instanceof JumpInsnNode resume) || resume.getOpcode() != Opcodes.IFEQ
                || nextCode(resume.label) != body.get(18) || !load(body.get(14), local.var)
                || !call(body.get(15), CALLBACK, "getReturnValue", "()Ljava/lang/Object;")
                || !type(body.get(16), Opcodes.CHECKCAST, LAZY_OPTIONAL) || body.get(17).getOpcode() != Opcodes.ARETURN) {
            return false;
        }
        for (int i = 0; i < 18; i++) lookup.instructions.remove(body.get(i));
        return true;
    }

    private static List<AbstractInsnNode> code(MethodNode method) {
        return Arrays.stream(method.instructions.toArray()).filter(insn -> insn.getOpcode() >= 0).toList();
    }

    private static AbstractInsnNode nextCode(AbstractInsnNode start) {
        while (start != null && start.getOpcode() < 0) start = start.getNext();
        return start;
    }

    private static boolean stored(AbstractInsnNode instruction, int index) {
        return instruction instanceof VarInsnNode var && var.getOpcode() == Opcodes.ASTORE && var.var == index;
    }

    private static boolean type(AbstractInsnNode instruction, int opcode, String expected) {
        return instruction instanceof TypeInsnNode type && type.getOpcode() == opcode && type.desc.equals(expected);
    }

    private static boolean call(AbstractInsnNode instruction, String owner, String name, String desc) {
        return instruction instanceof MethodInsnNode method && method.getOpcode() != Opcodes.INVOKESTATIC
                && method.owner.equals(owner) && method.name.equals(name) && method.desc.equals(desc);
    }
}
