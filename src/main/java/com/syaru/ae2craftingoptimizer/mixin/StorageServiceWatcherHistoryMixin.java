package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.me.helpers.InterestManager;
import appeng.me.service.StorageService;
import com.syaru.ae2craftingoptimizer.access.StorageWatcherHistoryAccess;
import com.syaru.ae2craftingoptimizer.integration.storage.FilteredStockMerge;
import com.syaru.ae2craftingoptimizer.integration.storage.StorageBusNetworkTotals;
import com.syaru.ae2craftingoptimizer.integration.storage.StorageWatcherSparseProof;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.Slice;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = StorageService.class, remap = false)
public abstract class StorageServiceWatcherHistoryMixin {
    @Shadow @Final private KeyCounter cachedAvailableStacks;
    @Shadow @Final private Object2LongMap<AEKey> cachedAvailableAmounts;
    @Shadow @Final private InterestManager<?> interestManager;
    @Unique private boolean aco$skipWatcherAmountsCopy;

    @Shadow
    private void postWatcherUpdate(AEKey key, long amount) {
        throw new AssertionError();
    }

    @Inject(method = "updateCachedStacks", at = @At(value = "FIELD",
            target = "Lappeng/me/service/StorageService;cachedStacksNeedUpdate:Z", opcode = Opcodes.PUTFIELD,
            shift = At.Shift.AFTER), cancellable = true, require = 1)
    private void aco$applyPublishedStorageChanges(CallbackInfo ci) {
        if (StorageWatcherHistoryAccess.PUBLISHED_DELTA_REFRESH && interestManager.getClass() == InterestManager.class
                && ((StorageWatcherHistoryAccess) this).aco$advancePublishedStorage(
                        cachedAvailableStacks, cachedAvailableAmounts,
                        this::aco$canNotifyPublishedChanges,
                        this::postWatcherUpdate)) {
            ci.cancel();
        }
    }

    @Unique
    private boolean aco$canNotifyPublishedChanges(List<StorageBusNetworkTotals.Amount> published) {
        return StorageWatcherSparseProof.canNotify(interestManager, published);
    }

    @Inject(method = "updateCachedStacks", at = @At(value = "INVOKE",
            target = "Lappeng/api/stacks/KeyCounter;removeEmptySubmaps()V", shift = At.Shift.AFTER),
            cancellable = true, require = 1)
    private void aco$skipIdenticalWatcherHistory(CallbackInfo ci) {
        var history = (StorageWatcherHistoryAccess) this;
        if (StorageWatcherHistoryAccess.PUBLISHED_DELTA_REFRESH) {
            // Removing empty primary groups can change the native iterator's order.
            history.aco$capturePublishedStorageOrder(cachedAvailableStacks);
        }
        int materialized = history.aco$bindAfterNative(cachedAvailableStacks, cachedAvailableAmounts);
        if (materialized >= 0) {
            if (materialized == 0) ci.cancel();
            return;
        }
        if ((interestManager.getClass() == InterestManager.class && interestManager.getAllStacksWatchers().isEmpty()
                && history.aco$applyUnwatchedAmounts(cachedAvailableStacks, cachedAvailableAmounts,
                        key -> !interestManager.containsKey(key), (key, amount) -> postWatcherUpdate(key, amount)))
                || history.aco$matchesWatcherHistory(cachedAvailableStacks)) {
            ci.cancel();
        }
    }

    @Redirect(method = "updateCachedStacks", at = @At(value = "INVOKE",
            target = "Lit/unimi/dsi/fastutil/objects/Object2LongMap;clear()V"), require = 1)
    private void aco$beginWatcherAmountsCopy(Object2LongMap<AEKey> knownAmounts) {
        var history = (StorageWatcherHistoryAccess) this;
        var delivery = history.aco$watcherDelivery();
        if (delivery != null && delivery.strictRecipients()) {
            if (history.aco$commitAfterNative(knownAmounts)) {
                aco$skipWatcherAmountsCopy = true;
                return;
            }
        } else if (delivery != null && delivery.isSparse()) {
            // The native notification pass returned successfully for every changed key.
            delivery.copyChangedHistory(knownAmounts);
            aco$skipWatcherAmountsCopy = true;
            return;
        }
        // Both native watcher notification passes have already finished at this point.
        aco$skipWatcherAmountsCopy = history.aco$updateWatcherAmounts(cachedAvailableStacks, knownAmounts);
        if (aco$skipWatcherAmountsCopy) return;
        if (knownAmounts.getClass() == Object2LongOpenHashMap.class) {
            history.aco$beginWatcherHistory(knownAmounts.size());
        }
        knownAmounts.clear();
    }

    @Redirect(method = "updateCachedStacks", slice = @Slice(from = @At(value = "INVOKE",
            target = "Lit/unimi/dsi/fastutil/objects/Object2LongMap;clear()V")),
            at = @At(value = "INVOKE", target = "Lappeng/api/stacks/KeyCounter;iterator()Ljava/util/Iterator;"),
            require = 1, allow = 1)
    private Iterator<Object2LongMap.Entry<AEKey>> aco$watcherAmountsCopySource(KeyCounter current) {
        // Keep the native RETURN for return-time callbacks even when the copy has no work.
        if (!aco$skipWatcherAmountsCopy) return FilteredStockMerge.orderedEntries(current);
        aco$skipWatcherAmountsCopy = false;
        return Collections.emptyIterator();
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
