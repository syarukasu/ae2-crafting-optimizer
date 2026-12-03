package com.syaru.ae2craftingoptimizer.mixin;

import appeng.parts.automation.ForgeExternalStorageStrategy;
import appeng.util.BlockApiCache;
import com.syaru.ae2craftingoptimizer.optimization.ProviderBlockObservation;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = ForgeExternalStorageStrategy.class, remap = false)
public interface ForgeExternalStrategyCacheAccessor extends ProviderBlockObservation.StrategyCache {
    @Override
    @Accessor("apiCache")
    BlockApiCache<?> aco$blockApiCache();

    @Override
    @Accessor("fromSide")
    Direction aco$fromSide();
}
