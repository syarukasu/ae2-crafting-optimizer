package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.config.Actionable;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.storage.MEStorage;
import appeng.me.storage.NetworkStorage;
import com.syaru.ae2craftingoptimizer.runtime.ledger.ExtractionOrder;
import java.util.List;
import java.util.NavigableMap;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Same locking and queue flush order as AE2 15.4.10, including exceptions from the storage. */
@Mixin(value = NetworkStorage.class, remap = false)
public abstract class NetworkExtractionMixin {
    @Shadow
    @Final
    private NavigableMap<Integer, List<MEStorage>> priorityInventory;
    @Shadow
    private boolean mountsInUse;
    @Unique
    private ExtractionOrder aco$extraction;

    @Shadow
    protected abstract boolean isQueuedForRemoval(MEStorage inventory);

    @Shadow
    protected abstract void flushQueuedOperations();

    @Inject(method = {"mount", "unmount"}, at = @At("TAIL"), require = 2)
    private void aco$forgetExtraction(CallbackInfo ci) {
        aco$extraction = null;
    }

    @Inject(method = "extract", at = @At("HEAD"), cancellable = true, require = 0)
    private void aco$orderedExtract(AEKey key, long amount, Actionable mode, IActionSource source,
            CallbackInfoReturnable<Long> cir) {
        if (mountsInUse || !aco$prepareOrder()) {
            return;
        }
        long extracted;
        mountsInUse = true;
        try {
            extracted = aco$extraction.extract(key, amount, mode, source);
        } finally {
            mountsInUse = false;
        }
        flushQueuedOperations();
        cir.setReturnValue(extracted);
    }

    @Unique
    private boolean aco$prepareOrder() {
        if (aco$extraction == null) {
            if (!ExtractionOrder.supported(this)) {
                return false;
            }
            aco$extraction = new ExtractionOrder(priorityInventory, this::isQueuedForRemoval);
        }
        return true;
    }
}
