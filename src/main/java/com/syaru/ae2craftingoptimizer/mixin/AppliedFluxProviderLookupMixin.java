package com.syaru.ae2craftingoptimizer.mixin;

import appeng.util.BlockApiCache;
import appeng.api.behaviors.ExternalStorageStrategy;
import com.syaru.ae2craftingoptimizer.optimization.ProviderBlockObservation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Keep the separate induction-port check in the original energy wrapper. */
@Pseudo
@Mixin(targets = "com.glodblock.github.appflux.common.me.strategy.FEExternalStorageStrategy", remap = false)
public abstract class AppliedFluxProviderLookupMixin implements ProviderBlockObservation.EnergyStrategy {
    @Shadow @Final private BlockApiCache<?> apiCache;
    @Shadow @Final private Direction fromSide;

    @Override
    public boolean aco$matchesAbsentEnergyFace(Object level, BlockPos pos, Direction side) {
        return fromSide == side && apiCache != null && apiCache.getClass() == BlockApiCache.class
                && apiCache instanceof ProviderBlockObservation.NativeLookup lookup
                && lookup.aco$matchesAbsentEnergyFace(level, pos);
    }

    @Redirect(
        method = "createWrapper(ZLjava/lang/Runnable;)Lappeng/api/storage/MEStorage;",
        at = @At(value = "INVOKE", target = "Lappeng/util/BlockApiCache;find(Lnet/minecraft/core/Direction;)Ljava/lang/Object;"),
        require = 1, allow = 1
    )
    private @Nullable Object aco$findLiveEnergy(BlockApiCache<?> cache, @Nullable Direction side) {
        return ProviderBlockObservation.findChemical((ExternalStorageStrategy) (Object) this, cache, side);
    }
}
