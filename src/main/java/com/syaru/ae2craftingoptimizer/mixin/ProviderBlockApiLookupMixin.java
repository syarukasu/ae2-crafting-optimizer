package com.syaru.ae2craftingoptimizer.mixin;

import appeng.capabilities.Capabilities;
import appeng.util.BlockApiCache;
import com.syaru.ae2craftingoptimizer.optimization.ProviderBlockObservation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = BlockApiCache.class, remap = false)
public abstract class ProviderBlockApiLookupMixin implements ProviderBlockObservation.NativeLookup {
    @Shadow @Final private ServerLevel level;
    @Shadow @Final private BlockPos fromPos;
    @Shadow @Final private Capability<?> capability;

    @Override
    public boolean aco$matchesAbsentFace(Object observedLevel, BlockPos observedPos) {
        return level == observedLevel && fromPos != null && fromPos.getClass() == BlockPos.class
                && fromPos.equals(observedPos)
                && capability != Capabilities.STORAGE
                && (capability == ForgeCapabilities.ITEM_HANDLER || capability == ForgeCapabilities.FLUID_HANDLER);
    }

    @Override
    public boolean aco$matchesAbsentChemicalFace(Object observedLevel, BlockPos observedPos) {
        return level == observedLevel && fromPos != null && fromPos.getClass() == BlockPos.class
                && fromPos.equals(observedPos)
                && capability != Capabilities.STORAGE
                && ProviderBlockObservation.isChemicalCapability(capability);
    }

    @Override
    public boolean aco$matchesAbsentEnergyFace(Object observedLevel, BlockPos observedPos) {
        return level == observedLevel && fromPos != null && fromPos.getClass() == BlockPos.class
                && fromPos.equals(observedPos) && capability == ForgeCapabilities.ENERGY;
    }

    // The Forge distribution has no refmap. AE2's packaged call uses the SRG member.
    @Redirect(method = "find", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;m_7702_(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/entity/BlockEntity;"),
            require = 0, allow = 1)
    private BlockEntity aco$reuseProvenAbsentTarget(ServerLevel level, BlockPos pos, Direction side) {
        return aco$locate(level, pos, side);
    }

    @Redirect(method = "find", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;getBlockEntity(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/entity/BlockEntity;"),
            require = 0, allow = 1)
    private BlockEntity aco$reuseMappedAbsentTarget(ServerLevel level, BlockPos pos, Direction side) {
        return aco$locate(level, pos, side);
    }

    @Unique
    private BlockEntity aco$locate(ServerLevel level, BlockPos pos, Direction side) {
        return ProviderBlockObservation.locate((BlockApiCache<?>) (Object) this, level, pos, side,
                capability == ForgeCapabilities.ITEM_HANDLER || capability == ForgeCapabilities.FLUID_HANDLER);
    }

    @Redirect(method = "find", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/entity/BlockEntity;getCapability(Lnet/minecraftforge/common/capabilities/Capability;Lnet/minecraft/core/Direction;)Lnet/minecraftforge/common/util/LazyOptional;"),
            require = 1, allow = 1)
    private <T> LazyOptional<T> aco$probeChemicalReceiver(BlockEntity target, Capability<T> cap, Direction side) {
        if (target instanceof ProviderBlockObservation.ChemicalReceiver receiver) {
            var cache = (BlockApiCache<?>) (Object) this;
            if (cap == Capabilities.STORAGE) {
                if (ProviderBlockObservation.isProviderStorageProbe(cache)
                        && receiver.aco$hasNoProviderCapability(cap)) return LazyOptional.empty();
            } else if (ProviderBlockObservation.isChemicalWrapperProbe(cache)
                    && receiver.aco$hasNoChemicalCapability(cap)) return LazyOptional.empty();
        }
        return target.getCapability(cap, side);
    }
}
