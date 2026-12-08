package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.config.Actionable;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.api.TrackedCell;
import com.syaru.ae2craftingoptimizer.runtime.InfinityRows;
import com.syaru.ae2craftingoptimizer.runtime.TrackedCellState;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import java.math.BigInteger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * M3: ExtendedAE Plus infinity cells journal the keys their MODULATE insert and extract moved. The
 * per-key answer reads the cell's own BigInteger table; the ledger trusts it only after a full listing
 * of the mount matched it row by row, so a differing clamp rule only costs the fast path.
 */
@Pseudo
@Mixin(targets = "com.extendedae_plus.api.storage.InfinityBigIntegerCellInventory", remap = false)
public abstract class InfinityCellTrackingMixin implements TrackedCell {
    @Unique
    private final TrackedCellState aco$state = new TrackedCellState();

    @Shadow
    protected abstract Object2ObjectMap<AEKey, BigInteger> getCellStoredMap();

    @Override
    public TrackedCellState aco$trackState() {
        return aco$state;
    }

    @Override
    public long aco$listedAmount(AEKey key) {
        return InfinityRows.clamp(getCellStoredMap().get(key));
    }

    @Override
    public Object aco$storeIdentity() {
        return getCellStoredMap();
    }

    @Inject(method = {"insert", "extract"}, at = @At("RETURN"), require = 2)
    private void aco$moved(AEKey what, long amount, Actionable mode, IActionSource source,
            CallbackInfoReturnable<Long> cir) {
        if (mode == Actionable.MODULATE && cir.getReturnValue() > 0) {
            aco$state.onMutation(what);
        }
    }
}
