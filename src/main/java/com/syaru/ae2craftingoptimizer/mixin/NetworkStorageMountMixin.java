package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import appeng.me.storage.NetworkStorage;
import com.syaru.ae2craftingoptimizer.runtime.LedgerHost;
import com.syaru.ae2craftingoptimizer.runtime.MountTable;
import com.syaru.ae2craftingoptimizer.runtime.PullCascade;
import java.util.List;
import java.util.NavigableMap;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * M3: exposes the mount table, counts every mount and unmount (drive, cell and bus changes) and remembers the
 * storage service whose ledger maintains it, for the storage buses of other grids that read that ledger. While
 * the ledger lists the mounts, the storage is marked in use as AE2's own listing marks it, and a listing that
 * comes back to it closes a cycle of storage buses ({@code PullCascade}).
 */
@Mixin(value = NetworkStorage.class, remap = false)
public abstract class NetworkStorageMountMixin implements MountTable {
    @Shadow
    @Final
    private NavigableMap<Integer, List<MEStorage>> priorityInventory;
    @Shadow
    private boolean mountsInUse;

    @Unique
    private int aco$mountGeneration;
    @Unique
    private LedgerHost aco$ledgerHost;
    @Unique
    private int aco$listingDepth;

    @Override
    public NavigableMap<Integer, List<MEStorage>> aco$mounts() {
        return priorityInventory;
    }

    @Override
    public boolean aco$mountsInUse() {
        return mountsInUse;
    }

    @Override
    public void aco$ledgerListing(int depth) {
        aco$listingDepth = depth;
        mountsInUse = depth != 0;
    }

    @Override
    public int aco$mountGeneration() {
        return aco$mountGeneration;
    }

    @Override
    public LedgerHost aco$ledgerHost() {
        return aco$ledgerHost;
    }

    @Override
    public void aco$bindLedgerHost(LedgerHost host) {
        aco$ledgerHost = host;
    }

    /** A listing reached this storage while its ledger lists the mounts: it came back, so it closes a cycle. */
    @Inject(method = "getAvailableStacks", at = @At("HEAD"), require = 1)
    private void aco$listed(KeyCounter out, CallbackInfo ci) {
        if (aco$listingDepth != 0) {
            PullCascade.listedWhileListing(aco$listingDepth);
        }
    }

    @Inject(method = {"mount", "unmount"}, at = @At("TAIL"), require = 2)
    private void aco$mountsChanged(CallbackInfo ci) {
        aco$mountGeneration++;
        PullCascade.mountsChanged();
    }
}
