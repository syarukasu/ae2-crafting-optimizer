package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.mekanism.MekanismRegistrationRoutes;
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
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "mekanism.common.tile.base.CapabilityTileEntity", remap = false)
public abstract class MekanismRegisteredTileRouteMixin extends TileEntityUpdateable {
    @Shadow @Final private CapabilityCache capabilityCache;

    protected MekanismRegisteredTileRouteMixin(TileEntityTypeRegistryObject<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @Inject(method = "getCapability", at = @At(value = "INVOKE",
            target = "Lmekanism/common/capabilities/CapabilityCache;canResolve(Lnet/minecraftforge/common/capabilities/Capability;)Z"),
            cancellable = true, require = 1, allow = 1)
    private <T> void aco$routeAfterLiveGuards(Capability<T> cap, Direction face, CallbackInfoReturnable<LazyOptional<T>> cir) {
        if (!MekanismRegistrationRoutes.ownsLookup() || capabilityCache.getClass() != CapabilityCache.class
                || !(capabilityCache instanceof MekanismRegistrationRoutes.Access index)) return;
        var routes = index.aco$currentRegistrations();
        if (routes == null) {
            if (!(level instanceof ServerLevel server) || !server.getServer().isSameThread()) return;
            routes = index.aco$publishRegistrations();
            if (routes == null) return;
        }
        // The original virtual isCapabilityDisabled just completed. Read the current generation
        // here, after any side/configuration/supplier callback that could register another owner.
        var resolver = routes.route(cap).resolver();
        cir.setReturnValue(resolver != null ? resolver.resolve(cap, face) : super.getCapability(cap, face));
    }
}
