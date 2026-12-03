package com.syaru.ae2craftingoptimizer.mekanism;

import com.syaru.ae2craftingoptimizer.integration.OptionalAddonMixinContracts;
import com.syaru.ae2craftingoptimizer.integration.ProviderLookupWitness;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.optimization.OrderedBalmDispatch;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import mekanism.api.RelativeSide;
import mekanism.common.capabilities.Capabilities;
import mekanism.common.integration.energy.EnergyCompatUtils;
import mekanism.common.integration.energy.IEnergyCompat;
import mekanism.common.lib.transmitter.TransmissionType;
import mekanism.common.tile.component.TileComponentConfig;
import net.minecraft.core.Direction;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

import static org.objectweb.asm.Opcodes.*;

/** Declares the sources of an exact Mekanism side-configuration predicate. No side or inventory result is retained. */
public final class DeclaredTransmissionTypes {
    private static volatile boolean inspected;
    private static volatile Domain domain;
    private static final String PACKAGE = "mekanism.common.integration.energy.";
    private static final String STRICT = PACKAGE + "StrictEnergyCompat";
    private static final String FLUX = PACKAGE + "fluxnetworks.FNEnergyCompat";
    private static final String FORGE = PACKAGE + "forgeenergy.ForgeEnergyCompat";
    private static final String CONFIG = "mekanism.common.tile.component.TileComponentConfig";
    private static final String SLOT_CONFIG = "mekanism.common.tile.component.config.ConfigInfo";
    private static volatile boolean nativeSlotLayout;

    private record Domain(Capability<?> storage, Capability<?> machine, VarHandle currentList, List<?> declarations) {
        boolean excludes(Capability<?> capability) {
            return (capability == storage || capability == machine) && currentList.get() == declarations;
        }
    }
    private DeclaredTransmissionTypes() {}

    public static void observeProviderSlotLayout(ClassNode target) {
        try {
            nativeSlotLayout = SLOT_CONFIG.equals(target.name.replace('/', '.'))
                    && "9a36aa9be2ecd33dd7556e14a9ed7994f3680240bf4d7e3724e78d118fd73479"
                    .equals(ProviderLookupWitness.digest(target));
        } catch (RuntimeException | LinkageError unrecognized) {
            nativeSlotLayout = false;
        }
    }

    public static boolean ownsProviderSlotRoutes() {
        return nativeSlotLayout && ProviderSlotOwner.VERIFIED;
    }

    public static void installProviderSlotRoutes(ClassNode target) {
        if (!nativeSlotLayout || !SLOT_CONFIG.equals(target.name.replace('/', '.'))) return;
        String side = "mekanism/api/RelativeSide";
        String slot = "Lmekanism/common/tile/component/config/slot/ISlotInfo;";
        String parameter = "(L" + side + ";)";
        var getter = target.methods.stream()
                .filter(method -> method.name.equals("getSlotInfo") && method.desc.equals(parameter + slot))
                .findFirst().orElse(null);
        if (getter == null || target.methods.stream().noneMatch(method -> method.name.equals("aco$providerSlotRoutes")
                && method.desc.equals(parameter + "[" + slot))) return;
        // A null route table executes the original method body. Slot predicates stay in the original caller.
        var fallback = new LabelNode();
        var route = new InsnList();
        route.add(new VarInsnNode(ALOAD, 0));
        route.add(new VarInsnNode(ALOAD, 1));
        route.add(new MethodInsnNode(INVOKEVIRTUAL, target.name, "aco$providerSlotRoutes", parameter + "[" + slot));
        route.add(new InsnNode(DUP));
        route.add(new JumpInsnNode(IFNULL, fallback));
        route.add(new VarInsnNode(ALOAD, 1));
        route.add(new MethodInsnNode(INVOKEVIRTUAL, side, "ordinal", "()I"));
        route.add(new InsnNode(AALOAD));
        route.add(new InsnNode(ARETURN));
        route.add(fallback);
        route.add(new InsnNode(POP));
        getter.instructions.insert(route);
    }

    private static final class ProviderSlotOwner {
        private static final boolean VERIFIED = ScopedTransformOwners.matchesSingleWovenMixin(SLOT_CONFIG,
                "ae2_crafting_optimizer.mixins.json:MekanismProviderSlotRoutesMixin");
    }

    static Map<Capability<?>, MekanismRegistrationRoutes.Route> fixedRoutes() {
        try {
            return FixedForms.ROUTES;
        } catch (LinkageError unavailable) {
            // Keep the original capability-to-config dispatch on other Forge layouts.
            return Map.of();
        }
    }

    private static final class FixedForms {
        private static final Map<Capability<?>, MekanismRegistrationRoutes.Route> ROUTES = build();

        private static Map<Capability<?>, MekanismRegistrationRoutes.Route> build() {
            var types = new IdentityHashMap<Capability<?>, MekanismRegistrationRoutes.Route>();
            // Keep the first matching branch if Forge supplies an aliased capability.
            types.putIfAbsent(ForgeCapabilities.ITEM_HANDLER, absent(TransmissionType.ITEM));
            types.putIfAbsent(Capabilities.GAS_HANDLER, absent(TransmissionType.GAS));
            types.putIfAbsent(Capabilities.INFUSION_HANDLER, absent(TransmissionType.INFUSION));
            types.putIfAbsent(Capabilities.PIGMENT_HANDLER, absent(TransmissionType.PIGMENT));
            types.putIfAbsent(Capabilities.SLURRY_HANDLER, absent(TransmissionType.SLURRY));
            types.putIfAbsent(Capabilities.HEAT_HANDLER, absent(TransmissionType.HEAT));
            types.putIfAbsent(ForgeCapabilities.FLUID_HANDLER, absent(TransmissionType.FLUID));
            return java.util.Collections.unmodifiableMap(types);
        }

        private static MekanismRegistrationRoutes.Route absent(TransmissionType type) {
            return new MekanismRegistrationRoutes.Route(false, false, null, type);
        }
    }

    public static boolean isDisabled(TileComponentConfig config, Capability<?> cap, Direction face,
            TransmissionType type) {
        if (type == null || config.getClass() != TileComponentConfig.class || !ConfigOwner.VERIFIED) {
            return isDisabled(config, cap, face);
        }
        // Keep the live config and side callback at their original points. Only capability-to-type dispatch was prepared.
        var settings = config.getConfig(type);
        if (settings == null || face == null) return false;
        var slot = settings.getSlotInfo(RelativeSide.fromDirections(config.tile.getDirection(), face));
        return slot == null || !slot.isEnabled();
    }

    public static boolean hasNoChemicalConfig(TileComponentConfig config, TransmissionType type) {
        return config == null || config.getClass() == TileComponentConfig.class
                && ConfigOwner.VERIFIED && config.getConfig(type) == null;
    }

    public static boolean hasNoProviderConfig(TileComponentConfig config, Capability<?> cap) {
        var d = domain;
        return config == null || d != null && config.getClass() == TileComponentConfig.class && d.excludes(cap);
    }

    private static final class ConfigOwner {
        private static final boolean VERIFIED = configIsOwned();
    }

    public static boolean isDisabled(TileComponentConfig config, Capability<?> cap, Direction face) {
        var d = domain;
        // After the one native certification, unrelated item/chemical/energy calls do not enter any ACO scope.
        if (cap == null || inspected && (d == null || cap != d.storage && cap != d.machine)) {
            return config.isCapabilityDisabled(cap, face);
        }
        if (!OrderedExecutionFeatures.crafting() || config.getClass() != TileComponentConfig.class) {
            return config.isCapabilityDisabled(cap, face);
        }
        var scope = OrderedBalmDispatch.currentScope();
        if (!(scope.isActive() && cap == appeng.capabilities.Capabilities.STORAGE
                || scope.isMachineLookup() && cap == appeng.capabilities.Capabilities.CRAFTING_MACHINE)) {
            return config.isCapabilityDisabled(cap, face);
        }
        if (d != null && d.excludes(cap)) {
            // Original EnergyCompatUtils registry read. The outer cache has already run all of its guards.
            cap.isRegistered();
            return false;
        }
        boolean result = config.isCapabilityDisabled(cap, face);
        if (!inspected) observeAfterNative();
        return result;
    }

    private static void observeAfterNative() {
        synchronized (DeclaredTransmissionTypes.class) {
            if (inspected) return;
            try {
                if (!ownedClasses()) return;
                var storage = untypedProviderCapability(appeng.capabilities.Capabilities.STORAGE);
                var machine = untypedProviderCapability(appeng.capabilities.Capabilities.CRAFTING_MACHINE);
                if (storage == null && machine == null) return;
                var types = MethodHandles.privateLookupIn(EnergyCompatUtils.class, MethodHandles.lookup())
                        .findStaticVarHandle(EnergyCompatUtils.class, "energyCompats", List.class);
                var list = (List<?>) types.get();
                if (list == null || list.getClass() != List.of(1, 2, 3).getClass() || list.size() != 3
                        || !exact(list.get(0), STRICT) || !exact(list.get(1), FLUX) || !exact(list.get(2), FORGE)) return;
                for (Object entry : list) {
                    // All three physically checked getCapability bodies read one final field. FN uses that same field
                    // in its override of isMatchingCapability. None of these calls invokes an energy config or isUsable.
                    var cap = ((IEnergyCompat) entry).getCapability();
                    if (cap == storage) storage = null;
                    if (cap == machine) machine = null;
                }
                if (storage != null || machine != null) domain = new Domain(storage, machine, types, list);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                // The already completed native query supplies its original result.
            } finally {
                inspected = true;
            }
        }
    }

    private static Capability<?> untypedProviderCapability(Capability<?> cap) {
        return cap != null && cap.getClass() == Capability.class && !FixedForms.ROUTES.containsKey(cap) ? cap : null;
    }

    private static boolean exact(Object value, String type) {
        return value != null && type.equals(value.getClass().getName())
                && value.getClass().getClassLoader() == DeclaredTransmissionTypes.class.getClassLoader();
    }

    private static boolean ownedClasses() {
        return configIsOwned()
                && pure(PACKAGE + "EnergyCompatUtils", "7bb9cb35225ae9bae866764a7fa6c0e9ba1b28b390832f9110e53e7af0f6e40b")
                && pure(PACKAGE + "IEnergyCompat", "d9d831193f58527faa4263b2b174fd8218f5354ae25b9c41c64afec24b46835f")
                && pure(STRICT, "9edcec9f492b673a3678df1a403a9d02a24bd50c168e210650f5ef11dc7f5131")
                && pure(FLUX, "570b66f91305fd590ce7b18640df62945605406dbcbc1ac40c962f1aa31eb770")
                && pure(FORGE, "7d71b8ee34447ed70cf1af7de39fa1d2f2e85836c7bbd52e23c1ce1ee6f788ff", Set.of(),
                       "mekanismoverflowenergy.mixins.json:ForgeEnergyCompatMixin", "mekanismoverflowenergy",
                       "dev/toapuro/mekanismoverflowenergy/mixin/ForgeEnergyCompatMixin.class", "5f08a409f9ae2227659aa2632848f7728903c2cbeb241f896c0a5e651dd0df27")
                && pure("mekanism.common.capabilities.Capabilities", "44af00f3f1e0951fb6ebe8a186857b0aef46bb713ea17315edc3a952f5be1b95")
                && OptionalAddonMixinContracts.matchesClass("forge", "net/minecraftforge/common/capabilities/Capability.class",
                        "0dc5c3df4c942ae9fb00668a2336cbf93de31d8e3ae182b1cfea44da1f534c37")
                && ScopedTransformOwners.matchesPhysical(Capability.class.getName(), Set.of(), Set.of());
    }

    private static boolean configIsOwned() {
        return pure(CONFIG, "af6192b8f345e32303ced3752052fd0be1a336506238e152dd451151a948e898", Set.of(),
                "ae2machines.mixins.json:MekBatchRouteConfigMixin", "ae2machines",
                "com/syaru/ae2machines/mixin/MekBatchRouteConfigMixin.class", "4f13e41c51d98a0644f8c11da835b0126cb603e637271f2ee06fd299c13c99f3");
    }

    private static boolean pure(String name, String sha) {
        return OptionalAddonMixinContracts.matchesClass("mekanism", name.replace('.', '/') + ".class", sha)
                && ScopedTransformOwners.matchesPhysical(name, Set.of(), Set.of());
    }

    private static boolean pure(String name, String sha, Set<String> required, String optional, String mod,
            String classPath, String mixinHash) {
        if (!OptionalAddonMixinContracts.matchesClass("mekanism", name.replace('.', '/') + ".class", sha)) return false;
        var allowed = new java.util.HashSet<>(required);
        if (OptionalAddonMixinContracts.matchesClass(mod, classPath, mixinHash)) allowed.add(optional);
        return ScopedTransformOwners.matchesPhysical(name, required, allowed);
    }
}
