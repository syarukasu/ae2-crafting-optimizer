package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.networking.IManagedGridNode;
import appeng.api.networking.ticking.TickRateModulation;
import appeng.api.stacks.GenericStack;
import appeng.helpers.patternprovider.PatternProviderLogic;
import com.syaru.ae2craftingoptimizer.optimization.ProviderBackoffTicker;
import java.util.List;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(value = PatternProviderLogic.class, remap = false)
public abstract class DirectPushProviderBackoffMixin implements ProviderBackoffTicker {
    @Shadow @Final private List<GenericStack> sendList;
    @Shadow @Final private IManagedGridNode mainNode;
    @Unique private boolean aco$inTick;
    @Unique private boolean aco$wokenDuringTick;
    @Unique private boolean aco$alertQueued;

    @Override
    public boolean aco$deferWake() {
        if (!mainNode.isActive()) return true;
        if (!aco$inTick) return false;
        aco$wokenDuringTick = true;
        return true;
    }

    @Override
    public void aco$enterTick() {
        aco$inTick = true;
        aco$wokenDuringTick = false;
    }

    @Override
    public TickRateModulation aco$exitTick(TickRateModulation rate) {
        aco$inTick = false;
        if (!aco$wokenDuringTick) return rate;
        aco$wokenDuringTick = false;
        if (sendList.isEmpty() || !mainNode.isActive()) return rate;
        if (!aco$alertQueued) {
            aco$alertQueued = true;
            ProviderBackoffTicker.runAtNextStart(this::aco$alertQueuedDevice);
        }
        return rate == TickRateModulation.SLOWER || rate == TickRateModulation.SLEEP
                ? TickRateModulation.URGENT : rate;
    }

    @Unique
    private void aco$alertQueuedDevice() {
        aco$alertQueued = false;
        if (sendList.isEmpty() || !mainNode.isActive()) return;
        mainNode.ifPresent((grid, node) -> grid.getTickManager().alertDevice(node));
    }
}
