package com.syaru.ae2craftingoptimizer.mixin;

import appeng.me.storage.CompositeStorage;
import com.syaru.ae2craftingoptimizer.runtime.CompositeSnapshot;
import com.syaru.ae2craftingoptimizer.runtime.CompositeView;
import com.syaru.ae2craftingoptimizer.runtime.ForeignMixins;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = CompositeStorage.class, remap = false)
public abstract class CompositeStorageViewMixin implements CompositeView {
    @Shadow
    private boolean forceCacheRebuild;
    @Unique
    private final CompositeSnapshot aco$published = new CompositeSnapshot();

    @Override
    public CompositeSnapshot aco$cache() {
        return aco$published;
    }

    @Override
    public boolean aco$canReadCache() {
        Class<?> storage = getClass();
        return !forceCacheRebuild && storage == CompositeStorage.class
                && !ForeignMixins.ledgerVetoed(CompositeStorage.class);
    }

    @Inject(method = "setStorages", at = @At("TAIL"), require = 1)
    private void aco$changedDelegate(CallbackInfo ci) {
        aco$published.invalidate();
    }
}
