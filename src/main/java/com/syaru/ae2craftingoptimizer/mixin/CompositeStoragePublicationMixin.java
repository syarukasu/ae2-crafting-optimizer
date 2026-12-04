package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEKey;
import appeng.me.storage.CompositeStorage;
import com.syaru.ae2craftingoptimizer.integration.storage.CompositeStoragePublication;
import com.syaru.ae2craftingoptimizer.integration.storage.CompositeStoragePublicationAccess;
import com.syaru.ae2craftingoptimizer.integration.storage.StorageBusReadSet;
import java.util.List;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = CompositeStorage.class, remap = false)
public abstract class CompositeStoragePublicationMixin implements CompositeStoragePublicationAccess {
    @Shadow private boolean forceCacheRebuild;
    @Unique private CompositeStoragePublicationAccess.Cache aco$cache;

    @Override
    public boolean aco$orderedcompletelyEmpty() {
        if (((Object) this).getClass() != CompositeStorage.class || forceCacheRebuild) return false;
        Object current = aco$cache;
        return current instanceof CompositeStoragePublicationAccess.Cache listing && listing.aco$orderedemptyTable();
    }

    @Override
    public boolean aco$appendOrderedStock(StorageBusReadSet<AEKey> target) {
        var cache = aco$cache;
        // Subscribe without triggering a rebuild. A required rebuild remains at the native read site.
        if (cache == null || ((Object) this).getClass() != CompositeStorage.class) return false;
        cache.aco$subscribeToStoragePublication();
        return !forceCacheRebuild && cache.aco$appendOrderedStock(target,
                () -> !forceCacheRebuild && aco$cache == cache);
    }

    @Override
    public CompositeStoragePublicationAccess.PreciseStock aco$observePreciseStock(List<AEKey> filter) {
        var cache = aco$cache;
        if (cache == null || ((Object) this).getClass() != CompositeStorage.class) return null;
        cache.aco$subscribeToStoragePublication();
        return forceCacheRebuild ? null : cache.aco$observePreciseStock(filter,
                () -> !forceCacheRebuild && aco$cache == cache);
    }

    @Override
    public boolean aco$hasSynchronousRebuild() {
        return forceCacheRebuild;
    }

    @Override
    public boolean aco$markSynchronousRebuild() {
        forceCacheRebuild = true;
        return true;
    }

    @Override
    public CompositeStoragePublication<AEKey> aco$subscribeToStoragePublication() {
        // A new CompositeStorage will initialize its cache with the first synchronous read or poll.
        return aco$cache == null ? null : aco$cache.aco$subscribeToStoragePublication();
    }

    @Redirect(method = {"onTick", "getAvailableStacks"}, at = @At(value = "INVOKE",
            target = "Lappeng/me/storage/CompositeStorage$InventoryCache;update()Z"), require = 2)
    private boolean aco$publishCacheUpdate(@Coerce Object cache) {
        aco$cache = (CompositeStoragePublicationAccess.Cache) cache;
        return aco$cache.aco$updateStoragePublication();
    }
}
