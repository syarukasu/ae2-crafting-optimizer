package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.behaviors.ExternalStorageStrategy;
import appeng.api.stacks.AEKeyType;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.diagnostics.ProviderTransferTrace;
import com.syaru.ae2craftingoptimizer.optimization.PatternTargetQueryScope;
import java.util.Map;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "appeng.helpers.patternprovider.PatternProviderTargetCache", remap = false)
public abstract class PatternProviderEmptyLaneExitMixin {
    @Shadow @Final private Map<AEKeyType, ExternalStorageStrategy> strategies;

    @Inject(method = "find()Lappeng/helpers/patternprovider/PatternProviderTarget;", at = @At(value = "INVOKE",
            target = "Ljava/util/Map;entrySet()Ljava/util/Set;"), cancellable = true, require = 0, allow = 1)
    private void aco$finishEmptyLaneQuery(CallbackInfoReturnable<PatternProviderTarget> cir) {
        if (PatternTargetQueryScope.allRequestedLanesAbsent(this, strategies)) {
            if (ProviderTransferTrace.REQUESTED) ProviderTransferTrace.emptyLaneResult("empty_lane_exit");
            cir.setReturnValue(null);
        }
    }
}
