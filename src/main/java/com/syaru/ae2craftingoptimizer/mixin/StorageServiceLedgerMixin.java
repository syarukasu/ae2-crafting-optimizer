package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.hooks.ticking.TickHandler;
import appeng.me.service.StorageService;
import appeng.me.storage.NetworkStorage;
import com.syaru.ae2craftingoptimizer.api.StorageVersion;
import com.syaru.ae2craftingoptimizer.runtime.ledger.FlatNetworkLedger;
import com.syaru.ae2craftingoptimizer.runtime.ledger.LedgerHost;
import com.syaru.ae2craftingoptimizer.v3.config.AcoFlags;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** M3: the cached inventory is maintained by difference instead of a full rebuild every tick. */
@Mixin(value = StorageService.class, remap = false)
public abstract class StorageServiceLedgerMixin implements LedgerHost, StorageVersion {
    @Shadow
    @Final
    private NetworkStorage storage;
    @Shadow
    @Final
    private KeyCounter cachedAvailableStacks;
    @Shadow
    @Final
    private Object2LongMap<AEKey> cachedAvailableAmounts;
    @Shadow
    private boolean cachedStacksNeedUpdate;

    @Unique
    private final FlatNetworkLedger aco$ledger = new FlatNetworkLedger();

    @Shadow
    private void postWatcherUpdate(AEKey what, long newAmount) {
        throw new AssertionError();
    }

    @Override
    public NetworkStorage aco$storage() {
        return storage;
    }

    @Override
    public KeyCounter aco$cachedStacks() {
        return cachedAvailableStacks;
    }

    @Override
    public Object2LongMap<AEKey> aco$cachedAmounts() {
        return cachedAvailableAmounts;
    }

    @Override
    public void aco$post(AEKey what, long amount) {
        postWatcherUpdate(what, amount);
    }

    @Override
    public FlatNetworkLedger aco$ledger() {
        return aco$ledger;
    }

    @Override
    public long aco$storageVersion() {
        return aco$ledger.version();
    }

    @Override
    public long aco$keyVersion(int keyId) {
        return aco$ledger.keyVersion(keyId);
    }

    /** Every published change, AE2's own or the ledger's, passes here: the key's and the grid's versions move. */
    @Inject(method = "postWatcherUpdate", at = @At("HEAD"), require = 1)
    private void aco$versionChanged(AEKey what, long newAmount, CallbackInfo ci) {
        aco$ledger.changed(what);
    }

    @Inject(method = "updateCachedStacks", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$updateByDifference(CallbackInfo ci) {
        if (!AcoFlags.ENABLE_FLAT_LEDGER) {
            aco$ledger.changedAll();
        } else if (aco$ledger.update(this, TickHandler.instance().getCurrentTick())) {
            cachedStacksNeedUpdate = false;
            ci.cancel();
        }
    }
}
