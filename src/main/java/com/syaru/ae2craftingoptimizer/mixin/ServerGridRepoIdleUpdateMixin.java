package com.syaru.ae2craftingoptimizer.mixin;

import appeng.me.Grid;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import it.unimi.dsi.fastutil.objects.ObjectSet;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "appeng.hooks.ticking.ServerGridRepo", remap = false)
public abstract class ServerGridRepoIdleUpdateMixin {
    @Shadow @Final private ObjectSet<Grid> toAdd;
    @Shadow @Final private ObjectSet<Grid> toRemove;
    @Unique private static volatile byte aco$ownership;

    @Inject(method = "updateNetworks", at = @At("HEAD"), cancellable = true, require = 0)
    private void aco$skipEmptyQueues(CallbackInfo callback) {
        if (OrderedExecutionFeatures.crafting() && toRemove.isEmpty() && toAdd.isEmpty() && aco$ownsRepo()) {
            callback.cancel();
        }
    }

    @Unique
    private static boolean aco$ownsRepo() {
        byte verdict = aco$ownership;
        if (verdict == 0) {
            try {
                verdict = ScopedTransformOwners.matchesSingleWovenMixin("appeng.hooks.ticking.ServerGridRepo",
                        "ae2_crafting_optimizer.mixins.json:ServerGridRepoIdleUpdateMixin") ? (byte) 1 : (byte) -1;
            } catch (RuntimeException | LinkageError unavailable) {
                verdict = -1;
            }
            aco$ownership = verdict;
        }
        return verdict > 0;
    }
}
