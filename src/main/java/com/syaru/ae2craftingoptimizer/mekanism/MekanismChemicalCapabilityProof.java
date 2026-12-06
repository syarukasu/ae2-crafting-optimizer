package com.syaru.ae2craftingoptimizer.mekanism;

import com.syaru.ae2craftingoptimizer.integration.ForgeCapabilityAbsence;
import mekanism.common.tile.base.CapabilityTileEntity;
import mekanism.common.tile.base.TileEntityUpdateable;
import mekanism.common.lib.transmitter.TransmissionType;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.CapabilityProvider;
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

    private static final boolean NATIVE_FORGE_FALLBACK = inheritsNativeForgeFallback();

    private MekanismChemicalCapabilityProof() {}

    private static boolean inheritsNativeForgeFallback() {
        try {
            return TileEntityUpdateable.class.getMethod("getCapability", Capability.class, Direction.class)
                    .getDeclaringClass() == CapabilityProvider.class;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return false;
        }
    }

    public static boolean noForgeAttachment(BlockEntity receiver, Capability<?> capability) {
        return NATIVE_FORGE_FALLBACK && ForgeCapabilityAbsence.excludes(receiver, capability);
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
                && noForgeAttachment(receiver, capability);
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
                && noForgeAttachment(receiver, capability);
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
                || route.resolver() == null && NATIVE_FORGE_FALLBACK
                    && ForgeCapabilityAbsence.excludesOnDirectRoute(receiver, capability));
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
                && noForgeAttachment(receiver, capability);
    }

}
