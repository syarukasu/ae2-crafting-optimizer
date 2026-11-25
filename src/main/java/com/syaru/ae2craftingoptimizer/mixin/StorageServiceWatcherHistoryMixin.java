package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.me.service.StorageService;
import com.syaru.ae2craftingoptimizer.access.StorageWatcherHistoryAccess;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = StorageService.class, remap = false)
public abstract class StorageServiceWatcherHistoryMixin {
    @Shadow @Final private KeyCounter cachedAvailableStacks;
    @Shadow @Final private Object2LongMap<AEKey> cachedAvailableAmounts;

    @Inject(method = "updateCachedStacks", at = @At(value = "INVOKE",
            target = "Lappeng/api/stacks/KeyCounter;removeEmptySubmaps()V", shift = At.Shift.AFTER),
            cancellable = true, require = 1)
    private void aco$skipIdenticalWatcherHistory(CallbackInfo ci) {
        if (((StorageWatcherHistoryAccess) this).aco$matchesWatcherHistory(cachedAvailableStacks)) {
            ci.cancel();
        }
    }

    @Inject(method = "updateCachedStacks", at = @At(value = "INVOKE",
            target = "Lit/unimi/dsi/fastutil/objects/Object2LongMap;clear()V"), cancellable = true, require = 1)
    private void aco$beforeWatcherHistoryCopy(CallbackInfo ci) {
        var history = (StorageWatcherHistoryAccess) this;
        // Both native watcher notification passes have already finished at this point.
        if (history.aco$updateWatcherAmounts(cachedAvailableStacks, cachedAvailableAmounts)) {
            ci.cancel();
        } else if (cachedAvailableAmounts.getClass() == Object2LongOpenHashMap.class) {
            history.aco$beginWatcherHistory(cachedAvailableAmounts.size());
        }
    }

    @Redirect(method = "updateCachedStacks", at = @At(value = "INVOKE",
            target = "Lit/unimi/dsi/fastutil/objects/Object2LongMap;put(Ljava/lang/Object;J)J"), require = 1)
    private long aco$copyWatcherAmount(Object2LongMap<AEKey> knownAmounts, Object key, long amount) {
        long previous = knownAmounts.put((AEKey) key, amount);
        ((StorageWatcherHistoryAccess) this).aco$recordWatcherAmount((AEKey) key, amount);
        return previous;
    }

    @Inject(method = "updateCachedStacks", at = @At("RETURN"), require = 1)
    private void aco$afterWatcherHistoryCopy(CallbackInfo ci) {
        ((StorageWatcherHistoryAccess) this).aco$finishWatcherHistory();
    }
}
