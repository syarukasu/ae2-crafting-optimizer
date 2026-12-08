package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.hooks.ticking.TickHandler;
import appeng.me.service.StorageService;
import appeng.me.storage.NetworkStorage;
import com.syaru.ae2craftingoptimizer.api.LedgerHost;
import com.syaru.ae2craftingoptimizer.runtime.AcoFlags;
import com.syaru.ae2craftingoptimizer.runtime.FlatNetworkLedger;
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
public abstract class StorageServiceLedgerMixin implements LedgerHost {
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

    @Inject(method = "updateCachedStacks", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$updateByDifference(CallbackInfo ci) {
        if (AcoFlags.ENABLE_FLAT_LEDGER && aco$ledger.update(this, TickHandler.instance().getCurrentTick())) {
            cachedStacksNeedUpdate = false;
            ci.cancel();
        }
    }
}
