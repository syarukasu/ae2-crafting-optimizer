package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.storage.MEStorage;
import appeng.me.storage.NetworkStorage;
import com.syaru.ae2craftingoptimizer.api.MountTable;
import java.util.List;
import java.util.NavigableMap;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** M3: exposes the mount table and counts every mount and unmount (drive, cell and bus changes). */
@Mixin(value = NetworkStorage.class, remap = false)
public abstract class NetworkStorageMountMixin implements MountTable {
    @Shadow
    @Final
    private NavigableMap<Integer, List<MEStorage>> priorityInventory;
    @Shadow
    private boolean mountsInUse;

    @Unique
    private int aco$mountGeneration;

    @Override
    public NavigableMap<Integer, List<MEStorage>> aco$mounts() {
        return priorityInventory;
    }

    @Override
    public boolean aco$mountsInUse() {
        return mountsInUse;
    }

    @Override
    public int aco$mountGeneration() {
        return aco$mountGeneration;
    }

    @Inject(method = {"mount", "unmount"}, at = @At("TAIL"), require = 2)
    private void aco$mountsChanged(CallbackInfo ci) {
        aco$mountGeneration++;
    }
}
