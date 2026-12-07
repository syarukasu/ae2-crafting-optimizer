package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.mekanism.MekanismRegistrationRoutes;
import com.syaru.ae2craftingoptimizer.mekanism.MekanismChemicalCapabilityProof;
import com.syaru.ae2craftingoptimizer.mekanism.MekanismDirectSink;
import com.syaru.ae2craftingoptimizer.runtime.routing.DirectPushRouter;
import com.syaru.ae2craftingoptimizer.optimization.ProviderBlockObservation;
import com.syaru.ae2craftingoptimizer.integration.storage.InfinityRefreshTrace;
import mekanism.common.capabilities.CapabilityCache;
import mekanism.common.lib.transmitter.TransmissionType;
import mekanism.common.registration.impl.TileEntityTypeRegistryObject;
import mekanism.common.tile.base.TileEntityUpdateable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "mekanism.common.tile.base.CapabilityTileEntity", remap = false)
public abstract class MekanismRegisteredTileRouteMixin extends TileEntityUpdateable
        implements ProviderBlockObservation.ChemicalReceiver, MekanismDirectSink.Owner {
    @Shadow @Final private CapabilityCache capabilityCache;
    @Unique private static final boolean ACO$REGISTERED_ROUTE_EXPERIMENT =
            Boolean.getBoolean("aco.measure.mekanismRegisteredRoute");

    protected MekanismRegisteredTileRouteMixin(TileEntityTypeRegistryObject<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @Override
    public boolean aco$hasNoChemicalCapability(Capability<?> cap) {
        boolean absent = capabilityCache instanceof MekanismRegistrationRoutes.Access index
                && MekanismChemicalCapabilityProof.isAbsent(this, index, cap);
        if (absent) ProviderBlockObservation.noteChemicalAbsence(this);
        return absent;
    }

    @Override
    public boolean aco$hasNoProviderCapability(Capability<?> cap) {
        boolean absent = capabilityCache instanceof MekanismRegistrationRoutes.Access index
                && MekanismChemicalCapabilityProof.isProviderCapabilityAbsent(this, index, cap);
        if (absent) ProviderBlockObservation.noteProviderStorageAbsence(this, cap);
        return absent;
    }

    @Override
    public boolean aco$hasNoForgeStorageCapability(Capability<?> cap) {
        return capabilityCache instanceof MekanismRegistrationRoutes.Access index
                && MekanismChemicalCapabilityProof.isForgeStorageAbsent(this, index, cap);
    }

    @Override
    public MekanismDirectSink.Face aco$openDirectFace(Direction face, Capability<?> chemical, boolean fluid) {
        boolean supported = switch (getClass().getName()) {
            case "mekanism.common.tile.machine.TileEntityMetallurgicInfuser",
                    "mekanism.common.tile.factory.TileEntityMetallurgicInfuserFactory" -> !fluid;
            case "mekanism.common.tile.machine.TileEntityPressurizedReactionChamber" -> true;
            case "mekanism.common.tile.factory.TileEntityItemStackToItemStackFactory",
                    "com.jerry.mekanism_extras.common.tile.factory.TileEntityItemStackToItemStackExtraFactory" ->
                    chemical == null && !fluid;
            default -> false;
        };
        if (!supported || isRemoved() || !(capabilityCache instanceof MekanismRegistrationRoutes.Access index)) {
            InfinityRefreshTrace.decline("directPush.unknownReceiver", this);
            return null;
        }
        long revision = index.aco$directRegistrationRevision();
        if (revision < 0 || !aco$checkAlternatePaths(index, face)) {
            return null;
        }
        // Bind the real, sided native handlers once. Keep their LazyOptionals as the
        // invalidation boundary; initial registration publication is optional.
        var item = getCapability(ForgeCapabilities.ITEM_HANDLER, face);
        var tank = chemical == null ? LazyOptional.empty() : getCapability(chemical, face);
        var fluidPort = fluid ? getCapability(ForgeCapabilities.FLUID_HANDLER, face) : LazyOptional.empty();
        return index.aco$directRegistrationRevision() == revision && item.isPresent()
                && (chemical == null || tank.isPresent()) && (!fluid || fluidPort.isPresent())
                ? new MekanismDirectSink.Face(revision, face, chemical, item, tank, fluidPort, fluid) : null;
    }

    @Override
    public boolean aco$directFaceLive(MekanismDirectSink.Face face) {
        if (isRemoved() || !face.item().isPresent()
                || face.chemicalCapability() != null && !face.chemical().isPresent()
                || face.hasFluid() && !face.fluid().isPresent()
                || !(capabilityCache instanceof MekanismRegistrationRoutes.Access index)
                || index.aco$directRegistrationRevision() != face.revision()) return false;
        TransmissionType chemicalType = face.chemicalCapability() == mekanism.common.capabilities.Capabilities.GAS_HANDLER
                ? TransmissionType.GAS : TransmissionType.INFUSION;
        return !index.aco$disabledByCurrentConfig(ForgeCapabilities.ITEM_HANDLER, face.side(), TransmissionType.ITEM)
                && (face.chemicalCapability() == null || !index.aco$disabledByCurrentConfig(
                        face.chemicalCapability(), face.side(), chemicalType))
                && (!face.hasFluid() || !index.aco$disabledByCurrentConfig(
                        ForgeCapabilities.FLUID_HANDLER, face.side(), TransmissionType.FLUID))
                && aco$checkAlternatePaths(index, face.side())
                && index.aco$directRegistrationRevision() == face.revision();
    }

    @Unique
    private boolean aco$checkAlternatePaths(MekanismRegistrationRoutes.Access index, Direction face) {
        var crafting = appeng.capabilities.Capabilities.CRAFTING_MACHINE;
        var storage = appeng.capabilities.Capabilities.STORAGE;
        if (!MekanismChemicalCapabilityProof.isDirectProviderCapabilityAbsent(this, index, crafting, face)
                && getCapability(crafting, face).isPresent()) {
            return InfinityRefreshTrace.decline("directPush.alternateCraftingMachine", this);
        }
        if (!MekanismChemicalCapabilityProof.isDirectProviderCapabilityAbsent(this, index, storage, face)
                && getCapability(storage, face).isPresent()) {
            return InfinityRefreshTrace.decline("directPush.alternateStorage", this);
        }
        return true;
    }

    @Inject(method = "getCapability", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private <T> void aco$resolveRegisteredCapability(Capability<T> cap, Direction face,
            CallbackInfoReturnable<LazyOptional<T>> cir) {
        if ((!ACO$REGISTERED_ROUTE_EXPERIMENT && !OrderedExecutionFeatures.crafting())
                || cap == null || cap.getClass() != Capability.class
                || !(capabilityCache instanceof MekanismRegistrationRoutes.Access index)) return;
        var routes = index.aco$currentRegistrations();
        if (routes == null) {
            if (MekanismRegistrationRoutes.lookupVetoed()
                    || !(level instanceof ServerLevel server) || !server.getServer().isSameThread()) return;
            routes = index.aco$publishRegistrations();
            if (routes == null) return;
        }
        var route = routes.route(cap);
        // Guarded capabilities still own their supplier order, mutations and exceptions.
        if (route.guarded()) return;
        if (!cap.isRegistered() || index.aco$disabledByCurrentConfig(cap, face, route.type())) {
            cir.setReturnValue(LazyOptional.empty());
            return;
        }
        if (index.aco$currentRegistrations() != routes) {
            // A live configuration callback changed registration. Resume at the native
            // post-permission boundary and do not run that callback a second time.
            cir.setReturnValue(capabilityCache.canResolve(cap)
                    ? capabilityCache.getCapabilityUnchecked(cap, face) : super.getCapability(cap, face));
            return;
        }
        var resolver = route.resolver();
        cir.setReturnValue(resolver != null ? resolver.resolve(cap, face) : super.getCapability(cap, face));
    }
}
