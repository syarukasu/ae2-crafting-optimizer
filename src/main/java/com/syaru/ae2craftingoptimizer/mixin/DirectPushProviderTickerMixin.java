package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.networking.IGridNode;
import appeng.api.networking.ticking.TickRateModulation;
import appeng.helpers.patternprovider.PatternProviderLogic;
import com.syaru.ae2craftingoptimizer.optimization.ProviderBackoffTicker;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "appeng.helpers.patternprovider.PatternProviderLogic$Ticker", remap = false)
public abstract class DirectPushProviderTickerMixin {
    @Shadow @Final PatternProviderLogic this$0;

    @Inject(method = "tickingRequest", at = @At("HEAD"), require = 1)
    private void aco$onTickHead(IGridNode node, int ticksSinceLastCall,
            CallbackInfoReturnable<TickRateModulation> cir) {
        if (this$0 instanceof ProviderBackoffTicker gate) gate.aco$enterTick();
    }

    @Inject(method = "tickingRequest", at = @At("RETURN"), cancellable = true, require = 1)
    private void aco$onTickReturn(IGridNode node, int ticksSinceLastCall,
            CallbackInfoReturnable<TickRateModulation> cir) {
        if (this$0 instanceof ProviderBackoffTicker gate) {
            TickRateModulation rate = cir.getReturnValue();
            TickRateModulation next = gate.aco$exitTick(rate);
            if (next != rate) cir.setReturnValue(next);
        }
    }
}
