package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.storage.MEStorage;
import com.syaru.ae2craftingoptimizer.integration.storage.TrackingStockDelegateAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

@Pseudo
@Mixin(targets = "net.oktawia.crazyae2addons.tracking.TrackingMEStorage", remap = false)
public interface CrazyAe2TrackingStockDelegateAccessor extends TrackingStockDelegateAccess {
    @Override
    @Accessor("delegate")
    MEStorage aco$getReadDelegate();
}
