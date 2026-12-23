package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.config.Actionable;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.me.cells.BasicCellInventory;
import com.syaru.ae2craftingoptimizer.runtime.TrackedCell;
import com.syaru.ae2craftingoptimizer.runtime.TrackedCellState;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** M3: AE2 basic cells journal the keys their MODULATE insert and extract moved. */
@Mixin(value = BasicCellInventory.class, remap = false)
public abstract class BasicCellTrackingMixin implements TrackedCell {
    @Unique
    private final TrackedCellState aco$state = new TrackedCellState();

    @Shadow
    protected abstract Object2LongMap<AEKey> getCellItems();

    @Override
    public TrackedCellState aco$trackState() {
        return aco$state;
    }

    @Override
    public long aco$listedAmount(AEKey key) {
        return getCellItems().getLong(key);
    }

    @Override
    public Object aco$storeIdentity() {
        return this;
    }

    @Inject(method = {"insert", "extract"}, at = @At("RETURN"), require = 2)
    private void aco$moved(AEKey what, long amount, Actionable mode, IActionSource source,
            CallbackInfoReturnable<Long> cir) {
        if (mode == Actionable.MODULATE && cir.getReturnValue() > 0) {
            aco$state.onMutation(what);
        }
    }
}
