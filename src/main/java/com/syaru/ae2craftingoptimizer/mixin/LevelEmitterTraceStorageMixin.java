package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.networking.storage.IStorageWatcherNode;
import appeng.api.stacks.AEKey;
import appeng.me.service.StorageService;
import com.syaru.ae2craftingoptimizer.access.StorageWatcherHistoryAccess;
import com.syaru.ae2craftingoptimizer.diagnostics.LevelEmitterTrace;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = StorageService.class, remap = false)
public abstract class LevelEmitterTraceStorageMixin {
    @Redirect(method = "postWatcherUpdate", at = @At(value = "INVOKE",
            target = "Lappeng/api/networking/storage/IStorageWatcherNode;onStackChange(Lappeng/api/stacks/AEKey;J)V"),
            require = 2, allow = 2)
    private void aco$observeStorageCallback(IStorageWatcherNode receiver, AEKey key, long amount) {
        var history = (Object) this instanceof StorageWatcherHistoryAccess access ? access : null;
        var delivery = history == null ? null : history.aco$watcherDelivery();
        var previous = LevelEmitterTrace.enterCallback(receiver, key, amount, delivery != null && delivery.isSparse());
        try {
            receiver.onStackChange(key, amount);
        } finally {
            LevelEmitterTrace.exitCallback(previous);
        }
    }
}
