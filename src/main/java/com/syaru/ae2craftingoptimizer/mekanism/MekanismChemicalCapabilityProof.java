package com.syaru.ae2craftingoptimizer.mekanism;

import com.syaru.ae2craftingoptimizer.integration.OptionalAddonMixinContracts;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import com.syaru.ae2craftingoptimizer.optimization.OrderedBalmDispatch;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.Set;
import mekanism.common.tile.base.CapabilityTileEntity;
import mekanism.common.tile.base.TileEntityUpdateable;
import mekanism.common.lib.transmitter.TransmissionType;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.CapabilityDispatcher;
import net.minecraftforge.common.capabilities.CapabilityProvider;
import net.minecraftforge.common.capabilities.ICapabilityProvider;
import net.minecraftforge.common.capabilities.ForgeCapabilities;

/** Proves absence after the live block lookup, before any receiver callback or lazy attachment. */
public final class MekanismChemicalCapabilityProof {
    private static final ClassValue<Boolean> NATIVE_DISPATCH = new ClassValue<>() {
        @Override protected Boolean computeValue(Class<?> type) {
            try {
                return type.getMethod("getCapability", Capability.class, Direction.class).getDeclaringClass()
                        == CapabilityTileEntity.class && MekanismRegistrationRoutes.ownsLookup();
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return false;
            }
        }
    };

    private MekanismChemicalCapabilityProof() {}

    public static boolean noForgeAttachment(BlockEntity receiver, Capability<?> capability) {
        return ForgeProvider.excludes(receiver, capability);
    }

    public static boolean isAbsent(TileEntityUpdateable receiver, MekanismRegistrationRoutes.Access index,
            Capability<?> capability) {
        var routes = index.aco$currentRegistrations();
        if (routes == null || capability == null || capability.getClass() != Capability.class) return false;
        var route = routes.route(capability);
        if (route.type() == null || !switch (route.type()) {
            case GAS, INFUSION, PIGMENT, SLURRY -> true;
            default -> false;
        } || !NATIVE_DISPATCH.get(receiver.getClass())) return false;

        // Neither branch reaches a conditional supplier or Forge's lazy provider machinery.
        if (!capability.isRegistered() || route.disabled()) return true;
        return !route.guarded() && route.resolver() == null && index.aco$hasNoChemicalConfig(route.type())
                && ForgeProvider.excludes(receiver, capability);
    }

    public static boolean isProviderCapabilityAbsent(TileEntityUpdateable receiver, MekanismRegistrationRoutes.Access index,
            Capability<?> capability) {
        var routes = index.aco$currentRegistrations();
        if (routes == null || capability == null || capability.getClass() != Capability.class
                || capability != appeng.capabilities.Capabilities.STORAGE
                    && capability != appeng.capabilities.Capabilities.CRAFTING_MACHINE
                || !NATIVE_DISPATCH.get(receiver.getClass())) return false;
        var route = routes.route(capability);
        if (!capability.isRegistered() || route.disabled()) return true;
        return !route.guarded() && route.resolver() == null && index.aco$hasNoProviderConfig(capability)
                && ForgeProvider.excludes(receiver, capability);
    }

    public static boolean isDirectProviderCapabilityAbsent(TileEntityUpdateable receiver,
            MekanismRegistrationRoutes.Access index, Capability<?> capability, Direction side) {
        var routes = index.aco$currentRegistrations();
        if (routes == null || !NATIVE_DISPATCH.get(receiver.getClass())) return false;
        var route = routes.route(capability);
        if (!capability.isRegistered() || route.disabled()) return true;
        // Read the native config on this face instead of requiring a separate
        // lookup scope to have published Mekanism's whole energy registry.
        return !route.guarded() && (index.aco$disabledByCurrentConfig(capability, side, route.type())
                || route.resolver() == null && ForgeProvider.excludes(receiver, capability));
    }

    public static boolean isForgeStorageAbsent(TileEntityUpdateable receiver, MekanismRegistrationRoutes.Access index,
            Capability<?> capability) {
        var routes = index.aco$currentRegistrations();
        if (routes == null || (capability != ForgeCapabilities.ITEM_HANDLER && capability != ForgeCapabilities.FLUID_HANDLER)
                || !NATIVE_DISPATCH.get(receiver.getClass())) return false;
        var route = routes.route(capability);
        if (route.type() != (capability == ForgeCapabilities.ITEM_HANDLER ? TransmissionType.ITEM : TransmissionType.FLUID)) {
            return false;
        }
        if (!capability.isRegistered() || route.disabled()) return true;
        return !route.guarded() && route.resolver() == null && index.aco$hasNoChemicalConfig(route.type())
                && ForgeProvider.excludes(receiver, capability);
    }

    private record ProviderFields(VarHandle lazy, VarHandle initialized, VarHandle valid, VarHandle dispatcher) {}
    private record DispatcherFields(VarHandle providers, VarHandle compiled) {}

    private static final class ForgeProvider {
        private static final ProviderFields PROVIDER = providerFields();

        static boolean excludes(BlockEntity tile, Capability<?> capability) {
            var current = PROVIDER;
            if (current == null || (boolean) current.lazy().get(tile) && !(boolean) current.initialized().get(tile)) {
                return false;
            }
            Object dispatcher = current.dispatcher().get(tile);
            if (dispatcher == null || !(boolean) current.valid().get(tile)) return true;
            return ForgeDispatcher.excludes((CapabilityDispatcher) dispatcher, capability);
        }

        private static ProviderFields providerFields() {
            try {
                var owner = CapabilityProvider.class;
                // Verify the actual inherited fallback. Other methods woven into BlockEntity are irrelevant here.
                if (TileEntityUpdateable.class.getMethod("getCapability", Capability.class, Direction.class)
                                .getDeclaringClass() != owner
                        || !nativeForge(owner, "91d7ff7fd801cbbd2f2db9da73b522660a9f449aca0a5c6ff7b90155116d483b")) return null;
                var access = MethodHandles.privateLookupIn(owner, MethodHandles.lookup());
                return new ProviderFields(access.findVarHandle(owner, "isLazy", boolean.class),
                        access.findVarHandle(owner, "initialized", boolean.class),
                        access.findVarHandle(owner, "valid", boolean.class),
                        access.findVarHandle(owner, "capabilities", CapabilityDispatcher.class));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return null;
            }
        }
    }

    private static final class ForgeDispatcher {
        private static final String HASH = "a846d830c797746a864a9c34093612b0e9f76d2902a2fde705115fda0b9e46ad";
        private static final DispatcherFields DISPATCHER = dispatcherFields();

        static boolean excludes(CapabilityDispatcher dispatcher, Capability<?> capability) {
            var current = DISPATCHER;
            if (current == null) return false;
            if (current.compiled() == null) return ((ICapabilityProvider[]) current.providers().get(dispatcher)).length == 0;
            var compiled = (ICapabilityProvider) current.compiled().get(dispatcher);
            return compiled != null && OrderedBalmDispatch.excludesFromExistingDispatcher(compiled, capability);
        }

        private static DispatcherFields dispatcherFields() {
            var owner = CapabilityDispatcher.class;
            String modern = "modernfix-modernfix.mixins.json:perf.faster_capabilities.CapabilityDispatcherMixin";
            try {
                var access = MethodHandles.privateLookupIn(owner, MethodHandles.lookup());
                if (nativeForge(owner, HASH)) {
                    return new DispatcherFields(access.findVarHandle(owner, "caps", ICapabilityProvider[].class), null);
                }
                if (OptionalAddonMixinContracts.matchesClass("modernfix",
                            "org/embeddedt/modernfix/common/mixin/perf/faster_capabilities/CapabilityDispatcherMixin.class",
                            "d21d83d0e9695d59b0937fa8056731293e963bd3d6f6578f56fd8fc2a1f3fd52")
                        && OptionalAddonMixinContracts.matchesClass("forge", owner.getName().replace('.', '/') + ".class", HASH)
                        && ScopedTransformOwners.matchesSingleWovenMixin(owner.getName(), modern)) {
                    return new DispatcherFields(null, access.findVarHandle(owner, "mfix$turboDispatcher", ICapabilityProvider.class));
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return null;
            }
            return null;
        }
    }

    private static boolean nativeForge(Class<?> type, String hash) {
        return OptionalAddonMixinContracts.matchesClass("forge", type.getName().replace('.', '/') + ".class", hash)
                && ScopedTransformOwners.matchesPhysical(type.getName(), Set.of(), Set.of());
    }
}
