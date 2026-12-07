package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.me.helpers.InterestManager;
import appeng.me.service.StorageService;
import appeng.me.storage.NetworkStorage;
import com.syaru.ae2craftingoptimizer.access.NetworkStorageMountsAccess;
import com.syaru.ae2craftingoptimizer.access.StorageRevisionAccess;
import com.syaru.ae2craftingoptimizer.access.StorageWatcherHistoryAccess;
import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import com.syaru.ae2craftingoptimizer.integration.storage.BasicCellPublicationAccess;
import com.syaru.ae2craftingoptimizer.integration.storage.InfinityStorageReadSet;
import com.syaru.ae2craftingoptimizer.integration.storage.SparseWatcherDelivery;
import com.syaru.ae2craftingoptimizer.integration.storage.StorageBusPublicationAccess;
import com.syaru.ae2craftingoptimizer.integration.storage.StorageBusNetworkTotals;
import com.syaru.ae2craftingoptimizer.integration.storage.StorageBusReadSet;
import com.syaru.ae2craftingoptimizer.integration.storage.StorageWatcherHistory;
import com.syaru.ae2craftingoptimizer.integration.storage.StorageWatcherSparseProof;
import com.syaru.ae2craftingoptimizer.optimization.StorageRevisionTracker;
import com.syaru.ae2craftingoptimizer.optimization.StorageRevisionState;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import java.util.List;
import java.util.function.ObjLongConsumer;
import java.util.function.Predicate;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** AE2が外部mountの変更を検出した時点で、旧計画を新要求から分離する。 */
@Mixin(value = StorageService.class, remap = false)
public abstract class StorageServiceCraftingPlanGenerationMixin
        implements StorageRevisionAccess, StorageWatcherHistoryAccess {
    @Unique
    private final StorageRevisionState aco$storageRevision = new StorageRevisionState();

    @Unique private StorageBusReadSet<AEKey> aco$watcherBaseline;
    @Unique private StorageBusReadSet<AEKey> aco$collectedPublications;
    @Unique private StorageBusReadSet<AEKey> aco$preparedMixedRead;
    @Unique private StorageBusNetworkTotals aco$networkTotals;
    @Unique private com.syaru.ae2craftingoptimizer.integration.storage.ResidentInfinityRows.Cache aco$residentCells;
    @Unique private StorageBusNetworkTotals aco$publishedHistoryTotals;
    @Unique private StorageBusNetworkTotals aco$copyingPublishedHistory;
    @Unique private int aco$publishedHistoryRows;
    @Unique private boolean aco$nativeRecipientUnproved;
    @Unique private boolean aco$notifyingPublishedChanges;
    @Unique private SparseWatcherDelivery aco$publishedWatcherDelivery;
    @Unique private StorageWatcherHistory aco$stagedNativeHistory;
    @Unique private int aco$stagedNativeCount;
    @Unique private com.syaru.ae2craftingoptimizer.integration.storage.StableVariantRanks aco$nativeRankWitness;
    @Unique private boolean aco$lastOwnedMounts;
    @Unique private int aco$rankRetry;
    @Unique private boolean aco$storageContentsChangedWhileRefreshing;
    @Unique private boolean aco$skipUnchangedWatcherScan;
    @Unique private boolean aco$refreshInProgress;
    @Unique private boolean aco$refreshInvalidated;
    @Unique private boolean aco$publishedAmountsPrepared;
    @Unique private StorageWatcherHistory aco$watcherHistory;
    @Unique private StorageWatcherHistory aco$capturingWatcherHistory;
    @Unique private boolean aco$watcherHistoryUnavailable;
    @Unique private boolean aco$watcherHistoryInvalidated;
    @Unique private int aco$watcherNotifications;
    @Unique private static final int WATCHER_HISTORY_RETRY_REFRESHES = 20;
    @Unique private int aco$watcherHistoryCaptureBackoff;
    @Unique private int aco$unwatchedAmountsBackoff;

    @Shadow
    @Final
    private NetworkStorage storage;

    @Shadow @Final private InterestManager<?> interestManager;

    @Shadow
    private void updateCachedStacks() {
        throw new AssertionError();
    }

    @Inject(method = "<init>", at = @At("RETURN"), require = 1)
    private void aco$registerNetworkStorageOwner(CallbackInfo ci) {
        StorageRevisionTracker.register(
                storage,
                (StorageService) (Object) this);
    }

    @Override
    public long aco$captureStorageRevision() {
        return aco$storageRevision.capture();
    }

    @Override
    public long aco$currentStorageRevision() {
        return aco$storageRevision.current();
    }

    @Override
    public void aco$advanceStorageRevision() {
        aco$storageRevision.advance();
    }

    @Redirect(method = {"onServerEndTick", "getCachedInventory"},
            at = @At(value = "INVOKE", target = "Lappeng/me/service/StorageService;updateCachedStacks()V"),
            require = 2)
    private void aco$runStorageRefresh(StorageService owner) {
        if (aco$refreshInProgress) {
            aco$stopPositiveVisit();
            var outerDelivery = aco$watcherDelivery();
            if (outerDelivery != null) {
                outerDelivery.retainNativePosition();
                aco$publishedWatcherDelivery = null;
            }
            aco$stagedNativeHistory = null;
            aco$stagedNativeCount = 0;
            aco$nativeRankWitness = null;
            aco$lastOwnedMounts = false;
            // The outer comparison no longer proves the state copied after watcher callbacks.
            aco$invalidatePublication();
            aco$networkTotals = null;
            aco$publishedHistoryTotals = null;
            aco$copyingPublishedHistory = null;
            aco$watcherHistory = null;
            aco$capturingWatcherHistory = null;
            aco$publishedAmountsPrepared = false;
            aco$watcherHistoryInvalidated = true;
            boolean outerRevisionAdvanced = aco$storageContentsChangedWhileRefreshing;
            aco$storageContentsChangedWhileRefreshing = false;
            try {
                updateCachedStacks();
            } finally {
                if (outerDelivery != null) aco$publishedWatcherDelivery = outerDelivery;
                aco$storageContentsChangedWhileRefreshing = outerRevisionAdvanced;
            }
            return;
        }
        aco$refreshInProgress = true;
        aco$refreshInvalidated = false;
        aco$nativeRecipientUnproved = false;
        aco$watcherHistoryInvalidated = false;
        aco$watcherNotifications = 0;
        if (aco$watcherHistoryCaptureBackoff > 0) aco$watcherHistoryCaptureBackoff--;
        if (aco$unwatchedAmountsBackoff > 0) aco$unwatchedAmountsBackoff--;
        aco$storageContentsChangedWhileRefreshing = false;
        aco$skipUnchangedWatcherScan = false;
        aco$publishedAmountsPrepared = false;
        aco$collectedPublications = null;
        aco$preparedMixedRead = null;
        boolean success = false;
        try {
            updateCachedStacks();
            success = true;
        } finally {
            aco$endPositiveVisit();
            aco$watcherBaseline = success && !aco$refreshInvalidated ? aco$collectedPublications : null;
            var delivery = aco$publishedWatcherDelivery;
            if (!success || (delivery != null && !delivery.isSparse())) {
                // An exposed counter or a new receiver may have left empty primary groups
                // after the native normalization point. Re-seed only after the next full refresh.
                aco$watcherBaseline = null;
                aco$networkTotals = null;
                aco$publishedHistoryTotals = null;
                aco$watcherHistory = null;
            }
            aco$copyingPublishedHistory = null;
            aco$capturingWatcherHistory = null;
            aco$collectedPublications = null;
            aco$preparedMixedRead = null;
            aco$stagedNativeHistory = null;
            aco$stagedNativeCount = 0;
            aco$nativeRankWitness = null;
            if (!success || aco$watcherHistoryInvalidated) aco$lastOwnedMounts = false;
            aco$refreshInProgress = false;
            aco$storageContentsChangedWhileRefreshing = false;
            aco$skipUnchangedWatcherScan = false;
            aco$publishedAmountsPrepared = false;
            aco$publishedWatcherDelivery = null;
        }
    }

    @Redirect(method = "updateCachedStacks", at = @At(value = "INVOKE",
            target = "Lappeng/api/stacks/KeyCounter;clear()V"), require = 1)
    private void aco$clearUnpreparedStorage(KeyCounter cached) {
        if (!aco$publishedAmountsPrepared) {
            aco$nativeRankWitness = null;
            if (aco$rankRetry > 0) aco$rankRetry--;
            else if (com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.storage() && aco$lastOwnedMounts && !aco$refreshInvalidated) {
                if (cached.getClass() == KeyCounter.class
                        && com.syaru.ae2craftingoptimizer.integration.storage.FilteredStockMerge.nativeOwners()) {
                    aco$nativeRankWitness = com.syaru.ae2craftingoptimizer.integration.storage.StableVariantRanks.captureBeforeNativeClear(cached);
                } else {
                    cached.clear();
                    aco$nativeRankWitness = com.syaru.ae2craftingoptimizer.integration.storage.StableVariantRanks.capture(cached);
                    return;
                }
            }
            cached.clear();
        }
    }

    @Redirect(method = "updateCachedStacks", at = @At(value = "INVOKE",
            target = "Lappeng/me/storage/NetworkStorage;getAvailableStacks(Lappeng/api/stacks/KeyCounter;)V"),
            require = 1)
    private void aco$collectStorageRefresh(NetworkStorage network, KeyCounter cached) {
        if (aco$publishedAmountsPrepared) {
            aco$publishedAmountsPrepared = false;
            aco$watcherBaseline = null;
            return;
        }
        var previous = aco$watcherBaseline;
        aco$watcherBaseline = null;
        var prepared = aco$preparedMixedRead;
        aco$preparedMixedRead = null;
        var fromInfinity = prepared != null && network == storage && !aco$refreshInvalidated && prepared.stayedPublished()
                ? prepared : aco$observeInfinityPublications(network);
        aco$lastOwnedMounts = com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.storage() && fromInfinity != null && fromInfinity.hasExactAmounts();
        var before = fromInfinity == null ? aco$observeStoragePublications(network) : fromInfinity;
        boolean usedTotals = before != null && aco$networkTotals != null
                && aco$networkTotals.write(before, cached);
        if (!usedTotals) {
            if (com.syaru.ae2craftingoptimizer.integration.storage.InfinityRefreshTrace.TICKS > 0) {
                com.syaru.ae2craftingoptimizer.integration.storage.InfinityRefreshTrace.count(
                        before == null ? "root.fresh.noReadSet"
                                : aco$networkTotals == null ? before.hasMultipleMounts() ? "root.fresh.noTotals"
                                        : "root.fresh.noTotals.singleMount" : "root.fresh.writeDeclined", 1);
            }
            aco$networkTotals = null;
            aco$publishedHistoryTotals = null;
            if (com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.storage()) {
                if (aco$residentCells == null) aco$residentCells = new com.syaru.ae2craftingoptimizer.integration.storage.ResidentInfinityRows.Cache();
                aco$residentCells.collect(network, cached);
            } else {
                aco$residentCells = null;
                network.getAvailableStacks(cached);
            }
        }
        // A synchronous rebuild invokes external code during collection. Keep the normal watcher
        // scan in that case because the shared cached counter can be observed or changed reentrantly.
        if (!aco$refreshInvalidated && before != null && before.stayedPublished()) {
            if (!usedTotals) {
                aco$networkTotals = StorageBusNetworkTotals.capture(cached, before, false);
            }
            // Infinity saturates the shared counter in mount order. A bounded seed across
            // positive-only Infinity leaves proves no intermediate saturation. The refresh
            // wrapper has already cleared both watcher fields when the seed is rejected.
            if (fromInfinity == null || aco$networkTotals != null) {
                aco$collectedPublications = before;
                aco$skipUnchangedWatcherScan = before.followsUnchanged(previous);
            } else if (aco$lastOwnedMounts && aco$nativeRankWitness != null) {
                // This witness is for the already normalized live counter only.
                aco$collectedPublications = before;
            }
        }
    }

    @Override
    public int aco$bindAfterNative(KeyCounter current, Object2LongMap<AEKey> previous) {
        if (interestManager.getClass() != InterestManager.class || !com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.storage() || (!aco$refreshInProgress || aco$refreshInvalidated || aco$watcherHistoryInvalidated) || !aco$hasLevelEmitterContinuation() || aco$watcherHistory == null || aco$publishedWatcherDelivery != null) return -1;
        StorageWatcherHistory captured = aco$watcherHistory;
        List<StorageBusNetworkTotals.Amount> changes = captured.stageNativeAmounts(current, previous);
        if (changes == null) return -1;
        if ((!aco$refreshInProgress || aco$refreshInvalidated || aco$watcherHistoryInvalidated) || aco$watcherHistory != captured || aco$publishedWatcherDelivery != null || !captured.stillValid()) return -1;
        if (changes.isEmpty()) return 0;
        SparseWatcherDelivery next = new SparseWatcherDelivery(current, changes, change -> captured.stillValid(), true);
        aco$stagedNativeHistory = captured;
        aco$stagedNativeCount = changes.size();
        aco$publishedWatcherDelivery = next;
        return 1;
    }

    @Override
    public boolean aco$commitAfterNative(Object2LongMap<AEKey> previous) {
        StorageWatcherHistory staged = aco$stagedNativeHistory;
        int count = aco$stagedNativeCount;
        SparseWatcherDelivery active = aco$publishedWatcherDelivery;
        /* Clear first so reentry cannot commit twice. Existing code owns aco$publishedWatcherDelivery teardown. */
        aco$stagedNativeHistory = null;
        aco$stagedNativeCount = 0;
        if (staged == null || count <= 0 || (!aco$refreshInProgress || aco$watcherHistoryInvalidated) || aco$watcherHistory != staged
                || active == null || !active.strictRecipients() || !active.isOnOwnerThread() || !active.isSparse()
                || !staged.stillValid()) return false;
        staged.commitAmounts(previous, count);
        return true;
    }

    @Override
    public boolean aco$advancePublishedStorage(KeyCounter current, Object2LongMap<AEKey> previous,
            Predicate<List<StorageBusNetworkTotals.Amount>> canNotifyChanges, ObjLongConsumer<AEKey> notifyChange) {
        var totals = aco$networkTotals;
        if (totals == null || aco$watcherHistoryInvalidated) return false;
        var observed = aco$observeInfinityPublications(storage);
        if (observed == null) observed = aco$observeStoragePublications(storage);
        if (observed == null) return false;
        var published = totals.advancePublished(observed, current, previous, key -> true);
        if (published == null) {
            // Before the usual collection, the current publications can still be the ones just
            // inspected for the delta. Withdraw them on reentry, invalidation or mount changes.
            if (observed.requiresPublishedTarget()) aco$preparedMixedRead = observed;
            return false;
        }

        if (com.syaru.ae2craftingoptimizer.integration.storage.InfinityRefreshTrace.TICKS > 0) {
            com.syaru.ae2craftingoptimizer.integration.storage.InfinityRefreshTrace.count("network.deltaApplied", 1);
            com.syaru.ae2craftingoptimizer.integration.storage.InfinityRefreshTrace.count("network.changedRows", published.size());
        }
        aco$collectedPublications = observed;
        if (observed.refreshesRepresentative()) {
            // Watcher history must be rebuilt in the native order even for an unchanged FE amount.
            // A point put would update the number but retain the old FluxKey for a later removal.
            aco$watcherHistory = null;
            aco$publishedHistoryTotals = null;
            aco$publishedAmountsPrepared = true;
            return false;
        }
        boolean historyReady = totals == aco$publishedHistoryTotals
                && previous.getClass() == Object2LongOpenHashMap.class && previous.size() == totals.publishedSize();
        if (historyReady && published.isEmpty()) return true;
        aco$watcherHistory = null;
        if (!historyReady || !canNotifyChanges.test(published)) {
            if (historyReady && aco$hasLevelEmitterContinuation()
                    && published.stream().allMatch(change -> StorageWatcherSparseProof.canVisitWithContinuation(
                            interestManager, change.key(), change.amount()))) {
                // The last native copy verified this normalized layout row for row.
                // advancePublished admits only positive amounts for the same key identities.
                aco$publishedWatcherDelivery = new SparseWatcherDelivery(current, published,
                        change -> StorageWatcherSparseProof.canVisitWithContinuation(
                                interestManager, change.key(), change.amount()));
            }
            // Unknown callbacks may refresh the cache or alter the recipients while iterating.
            // Keep the original notification and history passes with the cache already populated.
            aco$publishedAmountsPrepared = true;
            return false;
        }
        // All new amounts are visible before notification. If a callback throws,
        // leave the previous amounts intact, just as the native loops would.
        aco$notifyingPublishedChanges = true;
        try {
            for (var entry : published) notifyChange.accept(entry.key(), entry.amount());
        } finally {
            aco$notifyingPublishedChanges = false;
        }
        for (var entry : published) previous.put(entry.key(), entry.amount());
        return true;
    }

    @Override
    public SparseWatcherDelivery aco$watcherDelivery() {
        var delivery = aco$publishedWatcherDelivery;
        return delivery != null && delivery.isOnOwnerThread() ? delivery : null;
    }

    @Override
    public void aco$capturePublishedStorageOrder(KeyCounter current) {
        if (aco$collectedPublications != null && !aco$refreshInvalidated
                && (aco$networkTotals == null || !aco$networkTotals.hasPublishedOrder())) {
            aco$networkTotals = StorageBusNetworkTotals.capture(current, aco$collectedPublications, true, aco$nativeRankWitness);
            if (aco$networkTotals == null && aco$nativeRankWitness != null) aco$rankRetry = 20;
        }
    }

    @Unique
    private StorageBusReadSet<AEKey> aco$observeInfinityPublications(NetworkStorage network) {
        // The execution index treats fuzzy bound reads for an existing group as unnecessary.
        if (!InfinityStorageReadSet.enabled() || !aco$refreshInProgress || aco$refreshInvalidated
                || !ACOConfig.enableExactBigIntegerInventorySnapshots()
                || !ACOConfig.enableCountedProcessingTransfers()) return null;
        return InfinityStorageReadSet.observe(network);
    }

    @Unique
    private StorageBusReadSet<AEKey> aco$observeStoragePublications(NetworkStorage network) {
        if (!aco$refreshInProgress || aco$refreshInvalidated || !ACOConfig.enableExactBigIntegerInventorySnapshots()
                || network.getClass() != NetworkStorage.class
                || !(network instanceof NetworkStorageMountsAccess mounts) || mounts.aco$areMountsInUse()) {
            return null;
        }
        var priorities = mounts.aco$getPriorityInventory();
        if (priorities.isEmpty()) {
            return null;
        }
        StorageBusReadSet<AEKey> observed = null;
        for (var list : priorities.values()) {
            for (var storage : list) {
                // Forge AE2's built-in crafting sink accepts deliveries but has no available stock.
                if (storage.getClass().getName().equals("appeng.me.service.helpers.CraftingServiceStorage$1")) {
                    continue;
                }
                var source = storage instanceof BasicCellPublicationAccess cell ? cell.aco$basicCellPublication()
                        : storage instanceof StorageBusPublicationAccess decorated
                                ? decorated.aco$unfilteredStoragePublication() : null;
                if (source == null || source.latest() == null) {
                    return null;
                }
                if (observed == null) {
                    observed = new StorageBusReadSet<>();
                }
                if (!observed.add(source)) {
                    return null;
                }
            }
        }
        return observed;
    }

    @Inject(method = "updateCachedStacks", at = @At(value = "INVOKE",
            target = "Lappeng/api/stacks/KeyCounter;removeEmptySubmaps()V", shift = At.Shift.AFTER),
            cancellable = true, require = 1)
    private void aco$skipUnchangedWatcherScan(CallbackInfo ci) {
        if (aco$skipUnchangedWatcherScan && !aco$refreshInvalidated) {
            ci.cancel();
        }
    }

    @Override
    public boolean aco$applyUnwatchedAmounts(KeyCounter current, Object2LongMap<AEKey> previous,
            Predicate<AEKey> hasNoRecipient, ObjLongConsumer<AEKey> notifyChange) {
        var history = aco$watcherHistory;
        if (!aco$refreshInProgress || aco$refreshInvalidated || aco$watcherHistoryInvalidated || history == null
                || aco$unwatchedAmountsBackoff != 0
                || !ACOConfig.enableExactBigIntegerInventorySnapshots()) {
            return false;
        }
        if (history.hasMutableIdentities()) return false;
        // When any changed key can call out, the native pass must interleave its reads with each callback.
        int changed = history.prepareAmounts(current, previous, hasNoRecipient);
        if (changed < 0) {
            // Avoid repeating an expensive failed proof on a frequently watched or changing network.
            aco$unwatchedAmountsBackoff = WATCHER_HISTORY_RETRY_REFRESHES;
            return false;
        }
        // Keep the native change/revision hook and its ordering. There are no recipients in this pass.
        for (int index = 0; index < changed; index++) {
            notifyChange.accept(history.changedKey(index), history.changedAmount(index));
        }
        history.commitAmounts(previous, changed);
        return true;
    }

    @Override
    public boolean aco$matchesWatcherHistory(KeyCounter current) {
        return aco$refreshInProgress && !aco$refreshInvalidated && aco$watcherHistory != null
                && ACOConfig.enableExactBigIntegerInventorySnapshots() && aco$watcherHistory.matches(current);
    }

    @Override
    public boolean aco$updateWatcherAmounts(KeyCounter current, Object2LongMap<AEKey> previous) {
        if (aco$refreshInProgress && !aco$watcherHistoryInvalidated && aco$watcherHistory != null
                && ACOConfig.enableExactBigIntegerInventorySnapshots()) {
            boolean sparse = aco$watcherNotificationsAreSparse(previous.size());
            boolean allowDense = !sparse && !aco$watcherHistory.hasMutableIdentities()
                    && interestManager.getClass() == InterestManager.class && interestManager.isEmpty();
            if (sparse || allowDense) {
                if (aco$watcherHistory.updateAmounts(current, previous, allowDense)) return true;
                // Recreated identities on otherwise unchanged stock should not cause a new capture every tick.
                aco$watcherHistoryUnavailable = !aco$storageContentsChangedWhileRefreshing;
                aco$watcherHistoryCaptureBackoff = WATCHER_HISTORY_RETRY_REFRESHES;
            }
        }
        aco$watcherHistory = null;
        return false;
    }

    @Override
    public void aco$beginWatcherHistory(int previousSize) {
        if (PUBLISHED_DELTA_REFRESH) {
            aco$publishedHistoryTotals = null;
            aco$copyingPublishedHistory = null;
            var totals = aco$networkTotals;
            // A full copy that fits in the old table cannot rehash while clearing and
            // repopulating. Its later removal order is preserved by point updates.
            if (aco$refreshInProgress && !aco$watcherHistoryInvalidated && totals != null
                    && !aco$nativeRecipientUnproved && totals.hasPublishedOrder()
                    && totals.publishedSize() <= previousSize) {
                aco$copyingPublishedHistory = totals;
                aco$publishedHistoryRows = 0;
            }
        }
        if (aco$refreshInProgress && !aco$watcherHistoryInvalidated && !aco$watcherHistoryUnavailable
                && ACOConfig.enableExactBigIntegerInventorySnapshots()
                && (aco$watcherHistoryCaptureBackoff == 0 || !aco$storageContentsChangedWhileRefreshing)
                && aco$watcherNotificationsAreSparse(previousSize)) {
            aco$capturingWatcherHistory = new StorageWatcherHistory(previousSize);
        }
    }

    @Unique
    private boolean aco$watcherNotificationsAreSparse(int previousSize) {
        // Reusing native notifications avoids a separate pass on the common dense-change fallback.
        return aco$watcherNotifications <= Math.max(8, previousSize >>> 3);
    }

    @Override
    public void aco$recordWatcherAmount(AEKey key, long amount) {
        var totals = aco$copyingPublishedHistory;
        if (totals != null && !totals.matchesPublishedRow(aco$publishedHistoryRows++, key, amount)) {
            aco$copyingPublishedHistory = null;
        }
        if (aco$capturingWatcherHistory != null) {
            if (amount > 0 && StorageWatcherHistory.knownEligible(key)) {
                if (!aco$capturingWatcherHistory.record(key, amount)) {
                    aco$capturingWatcherHistory = null;
                } else if (aco$storageContentsChangedWhileRefreshing
                        && !aco$capturingWatcherHistory.supportsAmountUpdates()) {
                    // Keep the unchanged fast path eligible, but don't rebuild an unusable delta history
                    // every time a tagged-fluid network reports new quantities.
                    aco$capturingWatcherHistory = null;
                    aco$watcherHistoryCaptureBackoff = WATCHER_HISTORY_RETRY_REFRESHES;
                }
            } else {
                aco$capturingWatcherHistory = null;
                aco$watcherHistoryUnavailable = true;
            }
        }
    }

    @Override
    public void aco$finishWatcherHistory() {
        var totals = aco$copyingPublishedHistory;
        if (totals != null && totals == aco$networkTotals && !aco$watcherHistoryInvalidated
                && aco$publishedHistoryRows == totals.publishedSize()) {
            aco$publishedHistoryTotals = totals;
        }
        aco$copyingPublishedHistory = null;
        if (aco$capturingWatcherHistory != null && !aco$watcherHistoryInvalidated) {
            aco$watcherHistory = aco$capturingWatcherHistory;
        }
    }

    @Inject(method = "invalidateCache", at = @At("HEAD"), require = 1)
    private void aco$invalidateWatcherBaseline(CallbackInfo ci) {
        aco$invalidatePublication();
        aco$networkTotals = null;
        aco$publishedHistoryTotals = null;
        aco$copyingPublishedHistory = null;
        aco$watcherHistory = null;
        aco$watcherHistoryInvalidated = true;
    }

    @Unique
    private void aco$invalidatePublication() {
        aco$watcherBaseline = null;
        aco$collectedPublications = null;
        aco$preparedMixedRead = null;
        aco$skipUnchangedWatcherScan = false;
        aco$refreshInvalidated = true;
    }

    @Inject(method = "postWatcherUpdate", at = @At("HEAD"), require = 1)
    private void aco$rememberObservedStorageChange(AEKey what, long newAmount, CallbackInfo ci) {
        aco$watcherHistoryUnavailable = false;
        if (PUBLISHED_DELTA_REFRESH && aco$refreshInProgress && aco$networkTotals != null
                && !aco$notifyingPublishedChanges && !aco$nativeRecipientUnproved
                && !StorageWatcherSparseProof.canNotify(interestManager, what, newAmount)
                && !(aco$hasLevelEmitterContinuation()
                        && StorageWatcherSparseProof.canVisitWithContinuation(interestManager, what, newAmount))) {
            // A full native copy after a callback of unknown behavior must not seed
            // sparse notification history, even when it wrote the same number of rows.
            aco$nativeRecipientUnproved = true;
            aco$publishedHistoryTotals = null;
        }
        // Watchers can modify the shared available-stacks counter before vanilla copies it.
        aco$invalidatePublication();
        if (aco$refreshInProgress && aco$watcherNotifications < Integer.MAX_VALUE) {
            aco$watcherNotifications++;
        }
        // 同じrefresh内の二件目以降は、一つ目で進めたrevisionを共有する。
        if (aco$storageContentsChangedWhileRefreshing && aco$refreshInProgress) {
            return;
        }
        aco$storageContentsChangedWhileRefreshing = true;
        // watcherが例外を投げても変更済みcacheを旧revisionで公開しないよう、差分確定時に進める。
        aco$storageRevision.advance();
    }

}
