package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.me.service.StorageService;
import appeng.me.storage.NetworkStorage;
import com.syaru.ae2craftingoptimizer.access.NetworkStorageMountsAccess;
import com.syaru.ae2craftingoptimizer.access.StorageRevisionAccess;
import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import com.syaru.ae2craftingoptimizer.integration.storage.CompositeStoragePublication;
import com.syaru.ae2craftingoptimizer.integration.storage.StorageBusPublicationAccess;
import com.syaru.ae2craftingoptimizer.optimization.StorageRevisionTracker;
import com.syaru.ae2craftingoptimizer.optimization.StorageRevisionState;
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
        implements StorageRevisionAccess {
    @Unique
    private final StorageRevisionState aco$storageRevision = new StorageRevisionState();

    @Unique
    private boolean aco$storageContentsChangedWhileRefreshing;

    @Unique private CompositeStoragePublication.Delta<AEKey> aco$watcherBaseline;
    @Unique private CompositeStoragePublication.Delta<AEKey> aco$collectedPublication;
    @Unique private boolean aco$skipUnchangedWatcherScan;

    @Shadow
    @Final
    private NetworkStorage storage;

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

    @Inject(method = "updateCachedStacks", at = @At("HEAD"), require = 1)
    private void aco$beginStorageRefresh(CallbackInfo ci) {
        aco$storageContentsChangedWhileRefreshing = false;
        aco$skipUnchangedWatcherScan = false;
        aco$collectedPublication = null;
    }

    @Redirect(method = "updateCachedStacks", at = @At(value = "INVOKE",
            target = "Lappeng/me/storage/NetworkStorage;getAvailableStacks(Lappeng/api/stacks/KeyCounter;)V"),
            require = 1)
    private void aco$collectStorageRefresh(NetworkStorage network, KeyCounter cached) {
        var previous = aco$watcherBaseline;
        aco$watcherBaseline = null;
        var source = aco$singleUnfilteredBus(network);
        var before = source == null ? null : source.latest();
        network.getAvailableStacks(cached);
        var after = source == null ? null : source.latest();
        // A synchronous rebuild invokes external code during collection. Keep the normal watcher
        // scan in that case because the shared cached counter can be observed or changed reentrantly.
        aco$collectedPublication = after != null && before == after ? after : null;
        aco$skipUnchangedWatcherScan = aco$collectedPublication != null && after.followsUnchanged(previous);
    }

    @Unique
    private CompositeStoragePublication<AEKey> aco$singleUnfilteredBus(NetworkStorage network) {
        if (!ACOConfig.enableExactBigIntegerInventorySnapshots()
                || !(network instanceof NetworkStorageMountsAccess mounts) || mounts.aco$areMountsInUse()) {
            return null;
        }
        var priorities = mounts.aco$getPriorityInventory();
        if (priorities.size() != 1) {
            return null;
        }
        var list = priorities.firstEntry().getValue();
        return list.size() == 1 && list.get(0) instanceof StorageBusPublicationAccess bus
                ? bus.aco$unfilteredStoragePublication() : null;
    }

    @Inject(method = "updateCachedStacks", at = @At(value = "INVOKE",
            target = "Lappeng/api/stacks/KeyCounter;removeEmptySubmaps()V", shift = At.Shift.AFTER),
            cancellable = true, require = 1)
    private void aco$skipUnchangedWatcherScan(CallbackInfo ci) {
        if (aco$skipUnchangedWatcherScan) {
            aco$watcherBaseline = aco$collectedPublication;
            ci.cancel();
        }
    }

    @Inject(method = "invalidateCache", at = @At("HEAD"), require = 1)
    private void aco$invalidateWatcherBaseline(CallbackInfo ci) {
        aco$watcherBaseline = null;
        aco$collectedPublication = null;
        aco$skipUnchangedWatcherScan = false;
    }

    @Inject(method = "postWatcherUpdate", at = @At("HEAD"), require = 1)
    private void aco$rememberObservedStorageChange(AEKey what, long newAmount, CallbackInfo ci) {
        // Watchers can modify the shared available-stacks counter before vanilla copies it.
        aco$collectedPublication = null;
        // 同じrefresh内の二件目以降は、一つ目で進めたrevisionを共有する。
        if (aco$storageContentsChangedWhileRefreshing) {
            return;
        }
        aco$storageContentsChangedWhileRefreshing = true;
        // watcherが例外を投げても変更済みcacheを旧revisionで公開しないよう、差分確定時に進める。
        aco$storageRevision.advance();
    }

    @Inject(method = "updateCachedStacks", at = @At("RETURN"), require = 1)
    private void aco$finishStorageRefresh(CallbackInfo ci) {
        aco$watcherBaseline = aco$collectedPublication;
        // 次のrefreshが同じbooleanを再利用しないよう、正常終了時にも明示的に解除する。
        aco$storageContentsChangedWhileRefreshing = false;
    }

}
