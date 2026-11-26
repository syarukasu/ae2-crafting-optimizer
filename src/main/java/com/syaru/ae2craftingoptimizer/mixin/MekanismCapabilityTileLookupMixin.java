package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import com.syaru.ae2craftingoptimizer.mekanism.MekanismCapabilityLookup;
import mekanism.common.capabilities.CapabilityCache;
import mekanism.common.registration.impl.TileEntityTypeRegistryObject;
import mekanism.common.tile.base.TileEntityUpdateable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.util.LazyOptional;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Pseudo
@Mixin(targets = "mekanism.common.tile.base.CapabilityTileEntity", remap = false)
public abstract class MekanismCapabilityTileLookupMixin extends TileEntityUpdateable {
    @Shadow @Final private CapabilityCache capabilityCache;

    protected MekanismCapabilityTileLookupMixin(TileEntityTypeRegistryObject<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    /** @author ACO @reason Use one live resolver lookup while preserving the native disabled and fallback paths. */
    @Override
    @Overwrite
    public <T> LazyOptional<T> getCapability(Capability<T> capability, Direction side) {
        if (capabilityCache.isCapabilityDisabled(capability, side)) return LazyOptional.empty();
        if (ACOConfig.enableMekanismDeliveryQueries()
                && capabilityCache.getClass() == CapabilityCache.class
                && capabilityCache instanceof MekanismCapabilityLookup lookup) {
            return aco$resolveCapabilityOnce(lookup, capability, side);
        }
        if (capabilityCache.canResolve(capability)) return capabilityCache.getCapabilityUnchecked(capability, side);
        return super.getCapability(capability, side);
    }

    @Unique
    private <T> LazyOptional<T> aco$resolveCapabilityOnce(MekanismCapabilityLookup lookup,
            Capability<T> capability, Direction side) {
        // The pinned registry inserts only non-null resolver instances.
        var resolver = lookup.aco$findResolver(capability);
        return resolver == null ? super.getCapability(capability, side) : resolver.resolve(capability, side);
    }
}
