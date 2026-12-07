package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.integration.storage.FilteredStockMerge;
import com.syaru.ae2craftingoptimizer.integration.storage.NativePositiveLookup;
import com.syaru.ae2craftingoptimizer.integration.storage.PositiveSlotPass;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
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
    @Shadow @Final private Object2LongMap<AEKey> cachedAvailableAmounts;
    @Shadow @Final private appeng.me.helpers.InterestManager<?> interestManager;
    @Unique private PositiveSlotPass<AEKey> aco$positiveSlotCache;
    @Unique private volatile PositiveSlotPass<AEKey> aco$positiveVisit;
    @Unique private long aco$positiveCurrent;
    @Unique private boolean aco$nestedPositiveVisit;

    @Override public void aco$stopPositiveVisit() {
        aco$nestedPositiveVisit = true;
        var active = aco$positiveVisit;
        if (active != null) active.stop();
    }

    @Override public void aco$endPositiveVisit() {
        var active = aco$positiveVisit;
        aco$positiveVisit = null;
        if (active != null) active.end();
        aco$nestedPositiveVisit = false;
    }

    @Override
    public boolean aco$hasLevelEmitterContinuation() {
        return true;
    }

    @Inject(method = "getCachedInventory", at = @At("HEAD"), require = 1)
    private void aco$retainWatcherPositionBeforeReturningInventory(CallbackInfoReturnable<KeyCounter> cir) {
        var delivery = aco$watcherDelivery();
        if (delivery != null) delivery.retainNativePosition();
        var active = aco$positiveVisit;
        if (active != null) active.invalidate();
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
        if (delivery == null && !aco$nestedPositiveVisit && OrderedExecutionFeatures.storage()
                && interestManager.getClass() == appeng.me.helpers.InterestManager.class) {
            var proof = NativePositiveLookup.bind(counter, cachedAvailableAmounts);
            if (proof != null) {
                var active = aco$positiveSlotCache;
                if (active == null) aco$positiveSlotCache = active = new PositiveSlotPass<>();
                if (active.begin((it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap<AEKey>) cachedAvailableAmounts,
                        NativePositiveLookup::pureFlatKey, proof::recordable, proof::opaque)) aco$positiveVisit = active;
            }
        }
        return delivery == null ? FilteredStockMerge.orderedEntries(counter) : delivery;
    }

    @Redirect(method = "updateCachedStacks", at = @At(value = "INVOKE",
            target = "Lit/unimi/dsi/fastutil/objects/Object2LongMap;keySet()Lit/unimi/dsi/fastutil/objects/ObjectSet;"),
            require = 1)
    private ObjectSet<AEKey> aco$keysForRemovalPass(Object2LongMap<AEKey> previous) {
        var delivery = aco$watcherDelivery();
        // Only the callbacks can remove a row, and exposing the cache retains the real iterator.
        return delivery != null && delivery.isSparse() ? ObjectSets.emptySet() : previous.keySet();
    }

    @Redirect(method = "updateCachedStacks", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lit/unimi/dsi/fastutil/objects/Object2LongMap$Entry;getLongValue()J"), require = 1, allow = 1)
    private long aco$positiveCurrentAmount(Object2LongMap.Entry<AEKey> entry) {
        long value = entry.getLongValue();
        var active = aco$positiveVisit;
        if (active != null) aco$positiveCurrent = value;
        return value;
    }

    @Redirect(method = "updateCachedStacks", at = @At(value = "INVOKE",
            target = "Lit/unimi/dsi/fastutil/objects/Object2LongMap;getLong(Ljava/lang/Object;)J"), require = 1, allow = 1)
    private long aco$positiveOldAmount(Object2LongMap<AEKey> previous, Object rawKey) {
        var active = aco$positiveVisit;
        AEKey key = (AEKey) rawKey;
        return active == null ? previous.getLong(key) : active.readPrevious(previous, key, aco$positiveCurrent);
    }

    @Redirect(method = "updateCachedStacks", at = @At(value = "INVOKE",
            target = "Lit/unimi/dsi/fastutil/objects/ObjectSet;iterator()Lit/unimi/dsi/fastutil/objects/ObjectIterator;"), require = 1, allow = 1)
    private ObjectIterator<AEKey> aco$positiveRemainingRows(ObjectSet<AEKey> previousKeys) {
        var original = previousKeys.iterator();
        var active = aco$positiveVisit;
        return active == null ? original : active.remaining(original, cachedAvailableAmounts.size());
    }

    @Redirect(method = "postWatcherUpdate", at = @At(value = "INVOKE",
            target = "Lappeng/me/helpers/StackWatcher;getHost()Ljava/lang/Object;"), require = 2, allow = 2)
    private Object aco$retainWatcherPositionForNewRecipient(StackWatcher<?> watcher, AEKey key, long amount) {
        var delivery = aco$watcherDelivery();
        var active = aco$positiveVisit;
        if (active != null) active.invalidate();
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
