package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.mekanism.MekanismRegistrationRoutes;
import com.syaru.ae2craftingoptimizer.mekanism.MekanismChemicalCapabilityProof;
import com.syaru.ae2craftingoptimizer.optimization.ProviderBlockObservation;
import mekanism.common.capabilities.CapabilityCache;
import mekanism.common.registration.impl.TileEntityTypeRegistryObject;
import mekanism.common.tile.base.TileEntityUpdateable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.capabilities.Capability;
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
        implements ProviderBlockObservation.ChemicalReceiver {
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
