package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.storage.MEStorage;
import com.syaru.ae2craftingoptimizer.api.DelegateView;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;

/**
 * Crazy AE2 Addons' {@code TrackingMEStorage} (the inventory an ME interface shows a storage bus, wrapped to
 * record consumption) lists its {@code delegate} unchanged; the ledger sees through it (field read from the
 * 3.1.0 and 3.2.5 bytecode: {@code private final MEStorage delegate}). Not applied without Crazy AE2 Addons.
 */
@Pseudo
@Mixin(targets = "net.oktawia.crazyae2addons.tracking.TrackingMEStorage", remap = false)
public abstract class CrazyTrackingStorageViewMixin implements DelegateView {
    @Shadow
    @Final
    private MEStorage delegate;

    @Override
    public MEStorage aco$delegate() {
        return delegate;
    }
}
