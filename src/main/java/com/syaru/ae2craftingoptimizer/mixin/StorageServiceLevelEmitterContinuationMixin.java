package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.me.helpers.StackWatcher;
import appeng.me.service.StorageService;
import com.syaru.ae2craftingoptimizer.access.StorageWatcherHistoryAccess;
import com.syaru.ae2craftingoptimizer.diagnostics.LevelEmitterTrace;
import com.syaru.ae2craftingoptimizer.integration.storage.StorageWatcherSparseProof;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.ObjectSet;
import it.unimi.dsi.fastutil.objects.ObjectSets;
import java.util.Iterator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = StorageService.class, remap = false)
public abstract class StorageServiceLevelEmitterContinuationMixin implements StorageWatcherHistoryAccess {
    @Override
    public boolean aco$hasLevelEmitterContinuation() {
        return true;
    }

    @Inject(method = "getCachedInventory", at = @At("HEAD"), require = 1)
    private void aco$retainWatcherPositionBeforeReturningInventory(CallbackInfoReturnable<KeyCounter> cir) {
        var delivery = aco$watcherDelivery();
        if (delivery != null) delivery.retainNativePosition();
    }

    @Redirect(method = "updateCachedStacks", at = @At(value = "INVOKE",
            target = "Lappeng/api/stacks/KeyCounter;removeEmptySubmaps()V"), require = 1)
    private void aco$normalizeUnprovenGroups(KeyCounter counter) {
        var delivery = aco$watcherDelivery();
        // A sparse delivery uses the last normalized positive layout and only overwrites amounts.
        if (delivery == null || !delivery.isSparse()) counter.removeEmptySubmaps();
    }

    @Redirect(method = "updateCachedStacks", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lappeng/api/stacks/KeyCounter;iterator()Ljava/util/Iterator;"), require = 1)
    private Iterator<Object2LongMap.Entry<AEKey>> aco$firstWatcherPass(KeyCounter counter) {
        var delivery = aco$watcherDelivery();
        if (LevelEmitterTrace.ENABLED && delivery != null && delivery.isSparse()) LevelEmitterTrace.sparsePass();
        return delivery == null ? counter.iterator() : delivery;
    }

    @Redirect(method = "updateCachedStacks", at = @At(value = "INVOKE",
            target = "Lit/unimi/dsi/fastutil/objects/Object2LongMap;keySet()Lit/unimi/dsi/fastutil/objects/ObjectSet;"),
            require = 1)
    private ObjectSet<AEKey> aco$keysForRemovalPass(Object2LongMap<AEKey> previous) {
        var delivery = aco$watcherDelivery();
        // Only the callbacks can remove a row, and exposing the cache retains the real iterator.
        return delivery != null && delivery.isSparse() ? ObjectSets.emptySet() : previous.keySet();
    }

    @Redirect(method = "postWatcherUpdate", at = @At(value = "INVOKE",
            target = "Lappeng/me/helpers/StackWatcher;getHost()Ljava/lang/Object;"), require = 2, allow = 2)
    private Object aco$retainWatcherPositionForNewRecipient(StackWatcher<?> watcher, AEKey key, long amount) {
        var delivery = aco$watcherDelivery();
        if (delivery == null || !delivery.isSparse()) return watcher.getHost();
        if (delivery.strictRecipients() || watcher == null || watcher.getClass() != StackWatcher.class) delivery.retainNativePosition();
        Object host = watcher.getHost();
        // The native all-stack pass reads its recipients after the keyed pass, which
        // may have registered a new host during a world notification for this same key.
        if (delivery.isSparse() && !StorageWatcherSparseProof.canVisitReceiverWithContinuation(host, key, amount)) {
            delivery.retainNativePosition();
        }
        return host;
    }
}
