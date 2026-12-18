package com.syaru.ae2craftingoptimizer.runtime;

import appeng.capabilities.Capabilities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.fluids.capability.IFluidHandler;

/**
 * The fluid tanks around a provider at {@code origin}, through the face AE2's target uses: the block on side
 * {@code side}, its own face toward the provider unless {@code face} names another. A block that offers AE2's own
 * storage there is pushed into as ME storage, not through its tanks, so it reports none. Reused by its provider.
 */
public final class FluidLookup implements TankLookup {
    private Level level;
    private BlockPos origin = BlockPos.ZERO;

    /** Looks around {@code origin} in {@code at} from now on. */
    public FluidLookup at(Level at, BlockPos where) {
        this.level = at;
        this.origin = where;
        return this;
    }

    @Override
    public TankView tanks(Direction side, Direction face) {
        BlockEntity target = level == null ? null : level.getBlockEntity(origin.relative(side));
        Direction from = face == null ? side.getOpposite() : face;
        if (target == null || target.getCapability(Capabilities.STORAGE, from).isPresent()) {
            return null;
        }
        IFluidHandler handler = target.getCapability(ForgeCapabilities.FLUID_HANDLER, from).resolve().orElse(null);
        return FluidTanks.of(handler);
    }
}
